def log = new File(basedir, "build.log").text
assert log.contains('could not get release 0.0.9')
assert log.contains('demo-1.0.1.jar: no problems found')
