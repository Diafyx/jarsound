def log = new File(basedir, "build.log").text
assert log.contains('no earlier release found')
assert log.contains('brand-new-1.0.0.jar: no problems found')
