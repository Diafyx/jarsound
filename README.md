# jarsound

[![Maven Central](https://img.shields.io/maven-central/v/io.github.diafyx/jarsound-maven-plugin?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.diafyx/jarsound-maven-plugin)

**Is your JAR sound?** jarsound checks a JAR for packing mistakes before you publish it.

A release on Maven Central cannot be changed. If something is wrong inside the JAR, your users find it first, and you have to publish again. jarsound looks inside the finished JAR and tells you before that happens.

## Mistakes like these

All of these were published by well-known projects and reported by users. jarsound gives a warning for each one.

| Release | What went wrong | Rule |
|---|---|---|
| [jansi 2.4.1](https://issues.apache.org/jira/browse/MNG-8170) | A Windows file had a Linux name | `native-ending` |
| [Guava 33.7.0](https://github.com/google/guava/issues/8614) | A wrong setting made the compiler in JDK 9 crash | `multi-release` |
| [jersey-common 4.0.1](https://github.com/eclipse-ee4j/jersey/issues/6064) | A small update needed Java 21 instead of 17 | `java-version` |
| [junrar 7.5.6](https://github.com/junrar/junrar/issues/218) | A small update needed Java 17 instead of 8 | `java-version` |
| [HikariCP 6.3.1](https://github.com/brettwooldridge/HikariCP/issues/2342) | The module file was gone | `module-name` |
| [jffi 1.3.10](https://github.com/jnr/jffi/issues/138) | The Linux files did not load on older systems | `glibc-version` |

## Use it with Maven

Add this to your `pom.xml`. It runs in every `mvn verify` and `mvn deploy`.

```xml
<plugin>
  <groupId>io.github.diafyx</groupId>
  <artifactId>jarsound-maven-plugin</artifactId>
  <version>0.1.0</version>
  <executions>
    <execution>
      <goals>
        <goal>check</goal>
      </goals>
    </execution>
  </executions>
</plugin>
```

The plugin finds your last release by itself and compares the new JAR with it. Beta versions are skipped.

```
[WARNING] QUESTION module-name  module-info.class
[WARNING]   The last release had the module name com.zaxxer.hikari. This JAR has none.
[WARNING]   Why: Projects that use Java modules may no longer build with this release.
[WARNING]   Fix: If you did not plan this, put the module file or the name back.
```

It needs Maven 3.9 and Java 17 or newer to run. The JAR you check can be for any Java version.

## Errors and questions

- An **ERROR** is a mistake. It stops the build.
- A **QUESTION** may be on purpose. It never stops the build.

| Rule | It tells you when | Level |
|---|---|---|
| `native-platform` | a native file is for another CPU or system than its folder says | error |
| `native-ending` | a native file has the wrong ending for its system | error, or a question if your own code may load that name |
| `multi-release` | `Multi-Release: true` and `META-INF/versions` do not go together | error, or a question if nothing breaks |
| `java-version` | a small update needs a newer Java | question |
| `module-name` | the module file or the module name is gone or changed | question |
| `platform-gone` | native files for a system are gone | question |
| `glibc-version` | Linux files need a newer glibc | question |

The last four need an earlier release to compare with. Rule names will not change, so you can use them in scripts.

## Settings

| Setting | On the command line | What it does |
|---|---|---|
| `<planned>` | | Changes you planned, for one version, such as `2.0.1:java-version` |
| `<off>` | `-Djarsound.off=java-version` | Rules to turn off |
| `<previousVersion>` | `-Djarsound.previousVersion=1.4.0` | Compare with this release |
| `<compare>` | `-Djarsound.compare=false` | Do not compare with the last release |
| `<failOnError>` | `-Djarsound.failOnError=false` | Show errors, but do not stop the build |
| `<skip>` | `-Djarsound.skip` | Do not run |

`<planned>` works for one version only. In the next version the rule is on again, so you can leave the line there:

```xml
<configuration>
  <planned>
    <change>2.0.1:java-version</change>
  </planned>
</configuration>
```

## Use it without Maven

Download `jarsound-0.1.0.jar` from the [latest release](https://github.com/Diafyx/jarsound/releases/latest). It needs Java 17 or newer.

```
java -jar jarsound-0.1.0.jar my-library.jar
java -jar jarsound-0.1.0.jar --previous my-library-1.0.0.jar my-library-1.0.1.jar
```

Add `--json` for a result that scripts and other tools can read. The exit code is 0 for no errors, 1 for errors, and 2 if a file could not be checked.

### With Gradle or another build, on GitHub

Add this step to your workflow, after the step that builds your JAR. Change `com/example/my-library` to the group and name of your library, with `/` instead of the dots in the group. Change the other `my-library` to the name of your library too, and `build/libs` if your JAR is in another folder.

```yaml
- name: Check the JAR with jarsound
  run: |
    # Get jarsound, and check that it is the right file.
    curl -sSfLO https://github.com/Diafyx/jarsound/releases/download/v0.1.0/jarsound-0.1.0.jar
    echo "bb4aea7bbb8a358281b67c7ee807ecf6f99b3840d7db09baced1f0bc779b12cd  jarsound-0.1.0.jar" | sha256sum --check
    # Get your last release from Maven Central.
    central=https://repo1.maven.org/maven2/com/example/my-library
    last=$(curl -sSf $central/maven-metadata.xml | sed -n 's|.*<release>\(.*\)</release>.*|\1|p')
    curl -sSf -o last-release.jar $central/$last/my-library-$last.jar
    # Compare your new JAR with it.
    jar=$(ls build/libs/*.jar | grep -v -e -sources -e -javadoc)
    java -jar jarsound-0.1.0.jar --previous last-release.jar $jar
```

It needs Java 17 or newer and a Linux machine. It checks one JAR, and compares it with the newest release on Maven Central, which can also be a beta version. To compare with another release, write for example `last=1.4.0`. Before your first release there is nothing to compare with, so leave out the three lines for the last release and `--previous last-release.jar`.

## What it does not do

- It does not run or load your library. It only reads the file.
- When a folder name is not clear, it says nothing. So no warning does not prove that everything is right.
- It does not check if your API changed. [japicmp](https://github.com/siom79/japicmp) does that.
- It does not check all JARs of an application together. [JarHC](https://github.com/smarkwal/jarhc) does that.

## Build it

You need Java 17 or newer and Maven 3.9.

```
mvn verify
```

## Contributing

Did jarsound say something wrong about your JAR? Please [open an issue](https://github.com/Diafyx/jarsound/issues/new/choose). A false alarm is a bug.

See [CONTRIBUTING.md](CONTRIBUTING.md). To report a security issue, see [SECURITY.md](SECURITY.md).

## License

jarsound is licensed under the [Apache License, Version 2.0](LICENSE).
