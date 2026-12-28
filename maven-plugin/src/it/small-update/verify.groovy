def log = new File(basedir, "build.log").text
assert log.contains('QUESTION java-version  demo/Demo.class')
assert log.contains('demo-1.0.1-SNAPSHOT.jar compared with 1.0.0: 0 errors, 1 question')
assert !log.contains('could not')
