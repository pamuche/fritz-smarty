# Fritz!Smarty – common commands. Run `make` or `make help` for the list.

SHELL       := bash
APP_ID      := de.smarty.fritz
DEBUG_ID    := $(APP_ID).debug
GRADLE      := ./gradlew
SDK_DIR     := $(or $(ANDROID_HOME),$(shell sed -n "s/^sdk.dir=//p" local.properties 2>/dev/null),$(HOME)/Android/Sdk)
ADB         ?= $(or $(shell command -v adb),$(SDK_DIR)/platform-tools/adb)
DEBUG_APK   := app/build/outputs/apk/debug/app-debug.apk
RELEASE_APK := app/build/outputs/apk/release/app-release.apk

# Latest vX.Y.Z tag (v0.0.0 if none)
LAST_TAG := $(shell git tag --list 'v[0-9]*' --sort=-v:refname | head -1)
LAST_TAG := $(if $(LAST_TAG),$(LAST_TAG),v0.0.0)
V        := $(subst ., ,$(patsubst v%,%,$(LAST_TAG)))
MAJOR    := $(word 1,$(V))
MINOR    := $(word 2,$(V))
PATCH    := $(word 3,$(V))

.DEFAULT_GOAL := help
.PHONY: help build debug release test lint clean \
        devices connect pair disconnect install install-release run uninstall logcat log-crash shell screenshot \
        version release-patch release-minor release-major status pages

help: ## Show this help
	@awk 'BEGIN{FS=":.*## "} /^[a-zA-Z_-]+:.*## /{printf "  \033[36m%-16s\033[0m %s\n",$$1,$$2} /^##@/{printf "\n\033[1m%s\033[0m\n",substr($$0,5)}' $(MAKEFILE_LIST)

##@ Build
build: debug ## Alias for debug
debug: ## Build debug APK
	$(GRADLE) assembleDebug
release: ## Build signed release APK (needs keystore in local.properties)
	$(GRADLE) assembleRelease
	@echo "→ $(RELEASE_APK)"
test: ## Run unit tests
	$(GRADLE) testDebugUnitTest
lint: ## Run Android lint
	$(GRADLE) lintDebug
clean: ## Clean build outputs
	$(GRADLE) clean

##@ Phone (USB or Wi-Fi debugging)
devices: ## List connected devices
	$(ADB) devices -l
pair: ## Wi-Fi pairing (Android 11+): make pair IP=192.168.1.23:37000  (code from Dev options → Wireless debugging)
	@test -n "$(IP)" || { echo "usage: make pair IP=<ip:pairport>"; exit 1; }
	$(ADB) pair $(IP)
connect: ## Connect via Wi-Fi: make connect IP=192.168.1.23:41234
	@test -n "$(IP)" || { echo "usage: make connect IP=<ip:port>"; exit 1; }
	$(ADB) connect $(IP)
disconnect: ## Disconnect all Wi-Fi devices
	$(ADB) disconnect
install: ## Build + install debug APK on phone
	$(GRADLE) installDebug
install-release: release ## Build + install signed release APK
	$(ADB) install -r $(RELEASE_APK)
run: install ## Install debug build and launch it
	$(ADB) shell am start -n $(DEBUG_ID)/$(APP_ID).MainActivity
uninstall: ## Uninstall debug build
	-$(ADB) uninstall $(DEBUG_ID)
logcat: ## Live log of the running debug app
	@pid=$$($(ADB) shell pidof -s $(DEBUG_ID)); \
	test -n "$$pid" || { echo "app not running (try: make run)"; exit 1; }; \
	$(ADB) logcat --pid=$$pid
log-crash: ## Show recent crashes
	$(ADB) logcat -d -b crash
shell: ## Open adb shell
	$(ADB) shell
screenshot: ## Save phone screenshot to screenshot-<time>.png
	$(ADB) exec-out screencap -p > screenshot-$$(date +%Y%m%d-%H%M%S).png

##@ Deploy (tag → GitHub Release + F-Droid repo)
version: ## Show current and next versions
	@echo "current: $(LAST_TAG)"
	@echo "patch:   v$(MAJOR).$(MINOR).$(shell echo $$(($(PATCH)+1)))"
	@echo "minor:   v$(MAJOR).$(shell echo $$(($(MINOR)+1))).0"
	@echo "major:   v$(shell echo $$(($(MAJOR)+1))).0.0"
release-patch: ## Release next patch version (x.y.Z)
	@$(MAKE) --no-print-directory _tag NEW=v$(MAJOR).$(MINOR).$(shell echo $$(($(PATCH)+1)))
release-minor: ## Release next minor version (x.Y.0)
	@$(MAKE) --no-print-directory _tag NEW=v$(MAJOR).$(shell echo $$(($(MINOR)+1))).0
release-major: ## Release next major version (X.0.0)
	@$(MAKE) --no-print-directory _tag NEW=v$(shell echo $$(($(MAJOR)+1))).0.0
_tag:
	@test -z "$$(git status --porcelain)" || { echo "✗ uncommitted changes – commit first"; exit 1; }
	@test "$$(git branch --show-current)" = main || { echo "✗ not on main"; exit 1; }
	git pull --ff-only
	$(GRADLE) -q testDebugUnitTest
	@read -p "Release $(NEW) (was $(LAST_TAG))? [y/N] " a; [ "$$a" = y ] || exit 1
	git push origin main
	git tag -a $(NEW) -m "Release $(NEW)"
	git push origin $(NEW)
	@echo "✓ $(NEW) pushed – follow with: make status"
status: ## Watch the latest release workflow run
	gh run watch $$(gh run list -L 1 --json databaseId -q '.[0].databaseId') --exit-status
pages: ## Open the F-Droid repo page
	xdg-open https://pamuche.github.io/fritz-smarty/
