## Summary

<!-- Briefly describe what this pull request changes and why. -->

## Related Issues

<!-- Link related issues, e.g. Fixes #123 -->

## Verification

- [ ] Built cleanly with `./gradlew :bootstrap:neoforgeJar` on JDK 21.
- [ ] Tested on a NeoForge 1.21.1 server (preferably with `-Dmixin.debug.countInjections=true`), or explained below what was not run.
- [ ] Parallel switches in `prts-config/kernel.yml` remain default-off unless explicitly discussed.
- [ ] Changes target NeoForge 1.21.1 (`base/new-kernel`) and follow [CONTRIBUTING.md](CONTRIBUTING.md).

## Notes for Reviewers

<!-- Optional: mention trade-offs, thread-safety invariants, mod compatibility impact, or test steps. -->
