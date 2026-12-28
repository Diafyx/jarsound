def log = new File(basedir, "build.log").text
assert log.contains('Unknown rule in <off>: nonsense')
