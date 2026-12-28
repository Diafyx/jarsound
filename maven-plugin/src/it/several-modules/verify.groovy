def log = new File(basedir, "build.log").text
assert log.contains('this project has no JAR to check')
assert log.contains('demo-1.0.1.jar compared with 1.0.0: 0 errors, 1 question')
assert log.contains('other-1.0.1.jar: no problems found')
assert !log.contains('not marked as thread-safe')
