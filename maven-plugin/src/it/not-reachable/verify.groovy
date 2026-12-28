def log = new File(basedir, "build.log").text
assert log.contains('could not look for the last release')
assert !log.contains('no earlier release found')
