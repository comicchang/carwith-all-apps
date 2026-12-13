.PHONY: help check test-java test-unit test-immunity docs-check build

help:
	@echo "Targets: check, test-java, test-unit, test-immunity, docs-check, build"

check: test-java test-unit test-immunity docs-check

test-java:
	@mkdir -p out/test-classes
	@javac --release 11 -d out/test-classes \
		src/com/ooxxcc/carwithallapps/AppFilterPolicy.java \
		tests/AppFilterPolicyTest.java
	@java -cp out/test-classes com.ooxxcc.carwithallapps.AppFilterPolicyTest

test-unit:
	python3 -m unittest discover -s tests -p "test_*.py" -v

test-immunity:
	@python3 -c 'from pathlib import Path; gi = Path(".gitignore").read_text(); req = ["/.envs/", "*.jks", "out/", "*.apk", "*.dex"]; miss = [r for r in req if r not in gi]; assert not miss, miss; print("test-immunity OK")'

docs-check:
	@python3 -c 'from pathlib import Path; req = ["README.md", "README.en.md", "LICENSE", "NOTICE", "SECURITY.md", "CONTRIBUTING.md", "CHANGELOG.md", "ROADMAP.md", "CODE_OF_CONDUCT.md", "Makefile", "docs/INDEX.md", "docs/ARCHITECTURE.md", "docs/assets/architecture-overview.svg"]; missing = [f for f in req if not Path(f).is_file()]; assert not missing, missing; print("docs-check OK")'

build:
	./build.sh
