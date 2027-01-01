# Making a release

A release on Maven Central can never be changed or removed. So a tag starts the release, but a maintainer has to approve it once and publish it by hand.

1. Open a pull request that removes `-SNAPSHOT` from the version in `pom.xml`, `core/pom.xml` and `maven-plugin/pom.xml`. Update `CHANGELOG.md`. Merge it.
2. Check that the last runs of CI and macOS on `main` are green. If GitHub had no free macOS machine, start that run again.
3. Push a signed tag on that commit, for example `v0.1.0`. It must be `v` and the version in `pom.xml`.
4. The [Release workflow](.github/workflows/release.yml) builds and tests everything. Approve the `release` environment when it asks.
5. The workflow signs the files, uploads them and waits until Maven Central has checked them. Nothing is public yet.
6. Look at the files on the [deployments page](https://central.sonatype.com/publishing/deployments) and click **Publish**. If something is wrong, click **Drop** instead.
7. When the version is on Maven Central, publish the draft on the [releases page](https://github.com/Diafyx/jarsound/releases).
8. Open a pull request that sets the next version with `-SNAPSHOT`, and adds it to `CHANGELOG.md`. Put the released version, and the SHA-256 from its `SHA256SUMS`, into `README.md`. CI then tries the examples in the README with the released files.

If a step fails before you click **Publish**, nothing is public. Drop the upload if there is one, fix the problem, and use the next version number.

## Trial

A pull request that changes the release files does everything except the upload, with a key that is thrown away. You can also start a trial by hand on the Actions page.
