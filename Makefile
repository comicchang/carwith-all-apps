.PHONY: help check test-unit test-immunity docs-check build

help:
	@echo "Targets: check, test-unit, test-immunity, docs-check, build"

check: test-unit test-immunity docs-check

test-unit:
	python3 -m unittest discover -s tests -p "test_*.py" -v

test-immunity:
	@python3 -c 'from pathlib import Path; gi = Path(".gitignore").read_text(); req = ["/.envs/", "*.jks", "out/", "*.apk", "*.dex"]; miss = [r for r in req if r not in gi]; assert not miss, miss; print("test-immunity OK")'

docs-check:
	@python3 -c 'from pathlib import Path; req = ["README.md", "README.en.md", "LICENSE", "NOTICE", "SECURITY.md", "CONTRIBUTING.md", "CHANGELOG.md", "ROADMAP.md", "CODE_OF_CONDUCT.md", "Makefile", "docs/INDEX.md", "docs/ARCHITECTURE.md", "docs/assets/architecture-overview.svg"]; missing = [f for f in req if not Path(f).is_file()]; assert not missing, missing; print("docs-check OK")'

build:
	./build.sh
