def log = new File(basedir, "build.log").text
assert log.contains('ERROR multi-release')
assert log.contains('1 error, 0 questions')
