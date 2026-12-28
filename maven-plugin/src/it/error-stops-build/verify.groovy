def log = new File(basedir, "build.log").text
assert log.contains('ERROR multi-release  META-INF/MANIFEST.MF')
assert log.contains('jarsound found 1 error in the JAR')
