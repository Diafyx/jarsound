# Security policy

## Supported versions

jarsound has no release yet. Until 0.1.0 is out, fixes go to the `main` branch only.

After that, only the latest release gets security fixes. Older releases do not get fixes, so please upgrade.

## Reporting a vulnerability

Please do not report security issues in public issues, pull requests or discussions.

Report them privately through GitHub: <https://github.com/Diafyx/jarsound/security/advisories/new>. Only the maintainers can see the report.

Please include:

- What the issue is and what an attacker could do with it.
- The jarsound version or commit, your OS, and the Java version.
- Steps or a JAR that show the issue.

## What happens next

- We aim to reply within 7 days to confirm we got the report.
- We work on a fix in a private advisory and keep you updated there.
- When the fix is released, we publish the advisory. We credit you unless you ask us not to.

## What counts

jarsound reads JARs that it did not make. These are in scope:

- A crafted JAR that makes jarsound run code or write files.
- A crafted JAR that makes jarsound hang or use up all memory.
- File names in a JAR that change what your terminal shows.

A false alarm or a missed mistake is a normal bug. Please open a [bug report](https://github.com/Diafyx/jarsound/issues/new/choose).
