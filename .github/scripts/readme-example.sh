#!/usr/bin/env bash
# Makes a new project with the plugin lines from README.md, as a user would, and builds it.
# So it uses the released plugin from Maven Central, not the code in this repository.
# The project has the name of jarsound itself but no module name, so the plugin must find
# the last release of jarsound and ask about the module name.
set -euo pipefail

plugin=$(awk '/^```xml$/ { on = 1; next } /^```$/ { if (on) exit } on' README.md)
if [[ "$plugin" != *'<artifactId>jarsound-maven-plugin</artifactId>'* ]]; then
  echo "::error::The first XML example in README.md is not the plugin."
  exit 1
fi

dir=target/readme-example
rm -rf "$dir"
mkdir -p "$dir/src/main/java"
echo 'public class Example {}' > "$dir/src/main/java/Example.java"
cat > "$dir/pom.xml" << POM
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>io.github.diafyx</groupId>
  <artifactId>jarsound</artifactId>
  <version>999.0.0</version>
  <properties>
    <maven.compiler.release>17</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
  </properties>
  <build>
    <plugins>
$plugin
    </plugins>
  </build>
</project>
POM

"${MVN:-mvn}" --batch-mode --no-transfer-progress -f "$dir/pom.xml" verify | tee "$dir/build.log"
if ! grep -q 'QUESTION module-name' "$dir/build.log"; then
  echo "::error::The plugin did not compare the new JAR with the last release."
  exit 1
fi
