def log = new File(basedir, "build.log").text
assert log.contains('no problems found')
assert !log.contains('QUESTION')
