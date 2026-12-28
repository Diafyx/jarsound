package io.github.diafyx.jarsound.maven;

import io.github.diafyx.jarsound.Finding;
import io.github.diafyx.jarsound.JarChecker;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import javax.inject.Inject;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.resolution.VersionRangeRequest;
import org.eclipse.aether.resolution.VersionRangeResolutionException;
import org.eclipse.aether.resolution.VersionRangeResult;
import org.eclipse.aether.transfer.MetadataNotFoundException;
import org.eclipse.aether.version.Version;

/** Checks the JAR of this project for packing mistakes, and compares it with the last release. */
@Mojo(name = "check", defaultPhase = LifecyclePhase.VERIFY, threadSafe = true)
public class CheckMojo extends AbstractMojo {
    private static final Set<String> NOT_CHECKED = Set.of("sources", "javadoc", "tests", "test-sources", "test-javadoc");
    private static final Pattern NOT_FINAL = Pattern.compile("(?i).*(?:snapshot|alpha|beta|preview|milestone|[-.]rc|[-.]cr|[-.]m\\d|[-.]ea).*");

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    @Parameter(defaultValue = "${repositorySystemSession}", readonly = true, required = true)
    private RepositorySystemSession session;

    /** Do not run at all. */
    @Parameter(property = "jarsound.skip", defaultValue = "false")
    private boolean skip;

    /** Stop the build when there is an error. Questions never stop it. */
    @Parameter(property = "jarsound.failOnError", defaultValue = "true")
    private boolean failOnError;

    /** Compare with the last release. */
    @Parameter(property = "jarsound.compare", defaultValue = "true")
    private boolean compare;

    /** The release to compare with. If not set, the plugin takes the newest one below the version of this project. */
    @Parameter(property = "jarsound.previousVersion")
    private String previousVersion;

    /** Rules to turn off, such as java-version. */
    @Parameter(property = "jarsound.off")
    private List<String> off = new ArrayList<>();

    /**
     * Changes that are planned, for one version only, such as "2.0.1:java-version".
     * From the next version on, the rule works again, so you do not have to remove the line.
     */
    @Parameter
    private List<String> planned = new ArrayList<>();

    private final RepositorySystem repositories;

    @Inject
    public CheckMojo(RepositorySystem repositories) {
        this.repositories = repositories;
    }

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (skip) {
            getLog().info("jarsound is skipped.");
            return;
        }
        List<String> silent = silentRules();
        List<Artifact> jars = jars();
        if (jars.isEmpty()) {
            getLog().info("jarsound: this project has no JAR to check.");
            return;
        }
        int errors = 0;
        String previous = compare ? previousVersion(jars.get(0)) : null;
        for (Artifact jar : jars) {
            errors += check(jar, previous, silent);
        }
        if (errors > 0 && failOnError) {
            throw new MojoFailureException("jarsound found " + count(errors, "error")
                + " in the JAR, see above. To turn a rule off, add it to <off>.");
        }
    }

    private List<String> silentRules() throws MojoExecutionException {
        List<String> silent = new ArrayList<>(off);
        for (String line : planned) {
            int colon = line.lastIndexOf(':');
            if (colon < 1) {
                throw new MojoExecutionException("<planned> needs VERSION:RULE, such as 2.0.1:java-version, but found: " + line);
            }
            if (!JarChecker.RULES.contains(line.substring(colon + 1).strip())) {
                throw new MojoExecutionException("Unknown rule in <planned>: " + line + ". Rules: " + JarChecker.RULES);
            }
            if (line.substring(0, colon).strip().equals(version())) {
                silent.add(line.substring(colon + 1).strip());
            }
        }
        for (String rule : off) {
            if (!JarChecker.RULES.contains(rule)) {
                throw new MojoExecutionException("Unknown rule in <off>: " + rule + ". Rules: " + JarChecker.RULES);
            }
        }
        return silent;
    }

    /** The version of this project without -SNAPSHOT. */
    private String version() {
        return project.getVersion().replaceFirst("-SNAPSHOT$", "");
    }

    /** The main JAR, and extra ones such as those with native files for one system. */
    private List<Artifact> jars() {
        List<Artifact> all = new ArrayList<>();
        all.add(project.getArtifact());
        all.addAll(project.getAttachedArtifacts());
        all.removeIf(a -> {
            File file = a.getFile();
            return file == null || !file.isFile() || !file.getName().endsWith(".jar")
                || a.getClassifier() != null && NOT_CHECKED.contains(a.getClassifier());
        });
        return all;
    }

    private int check(Artifact jar, String previous, List<String> silent) throws MojoExecutionException {
        Path file = jar.getFile().toPath();
        Path old = previous == null ? null : download(jar, previous);
        List<Finding> findings;
        try {
            findings = new ArrayList<>(JarChecker.check(file, old));
        } catch (IOException e) {
            throw new MojoExecutionException("jarsound cannot read " + file + " or " + old + ": " + e.getMessage(), e);
        }
        findings.removeIf(f -> silent.contains(f.rule()));
        int errors = 0;
        for (Finding f : findings) {
            if (f.level() == Finding.Level.ERROR) {
                errors++;
                f.lines().forEach(getLog()::error);
            } else {
                f.lines().forEach(getLog()::warn);
            }
        }
        getLog().info("jarsound: " + file.getFileName() + (old == null ? "" : " compared with " + previous) + ": "
            + (findings.isEmpty() ? "no problems found" : count(errors, "error") + ", " + count(findings.size() - errors, "question")));
        return errors;
    }

    private static String count(int n, String word) {
        return n + " " + word + (n == 1 ? "" : "s");
    }

    /** The newest final release below this version, or null. */
    private String previousVersion(Artifact jar) {
        if (previousVersion != null && !previousVersion.isBlank()) {
            return previousVersion;
        }
        VersionRangeRequest request = new VersionRangeRequest(coordinates(jar, "(," + version() + ")"), remotes(), null);
        try {
            VersionRangeResult result = repositories.resolveVersionRange(session, request);
            List<Version> versions = result.getVersions();
            for (int i = versions.size() - 1; i >= 0; i--) {
                if (!NOT_FINAL.matcher(versions.get(i).toString()).matches()) {
                    return versions.get(i).toString();
                }
            }
            // Not found is a normal answer for a first release. Any other problem means that we do not know.
            for (Exception e : result.getExceptions()) {
                if (!(e instanceof MetadataNotFoundException)) {
                    getLog().warn("jarsound: could not look for the last release, so nothing is compared: " + e.getMessage());
                    return null;
                }
            }
            getLog().info("jarsound: no earlier release found, so there is nothing to compare with.");
        } catch (VersionRangeResolutionException e) {
            getLog().warn("jarsound: could not look for the last release, so nothing is compared: " + e.getMessage());
        }
        return null;
    }

    private Path download(Artifact jar, String version) {
        try {
            ArtifactRequest request = new ArtifactRequest(coordinates(jar, version), remotes(), null);
            return repositories.resolveArtifact(session, request).getArtifact().getFile().toPath();
        } catch (ArtifactResolutionException e) {
            getLog().warn("jarsound: could not get release " + version + ", so nothing is compared: " + e.getMessage());
            return null;
        }
    }

    private List<RemoteRepository> remotes() {
        return project.getRemoteProjectRepositories();
    }

    private static DefaultArtifact coordinates(Artifact jar, String version) {
        String classifier = jar.getClassifier() == null ? "" : jar.getClassifier();
        return new DefaultArtifact(jar.getGroupId(), jar.getArtifactId(), classifier, "jar", version);
    }
}
