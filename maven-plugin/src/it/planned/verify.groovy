def log = new File(basedir, "build.log").text
assert log.contains('compared with 1.0.0: no problems found')
assert !log.contains('QUESTION')
