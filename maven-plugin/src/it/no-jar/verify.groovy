def log = new File(basedir, "build.log").text
assert log.contains('this project has no JAR to check')
