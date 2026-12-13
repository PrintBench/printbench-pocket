# Instructions for coding agents

Read [CLAUDE.md](CLAUDE.md) first. It is the project guide for every agent.
Follow [CONTRIBUTING.md](CONTRIBUTING.md) for branch names and pull requests.

- Before changing verification scripts, tests or smoke scenarios, read
  [docs/testing.md](docs/testing.md). Identify the behaviour each check protects.
  Never skip, remove or weaken a check to get a change through.
- Plan the work in complete screens or feature slices. Check each finished
  slice, rerun failing checks after fixes and run the full build once at the end.
- Keep credentials and real workshop data out of fixtures, logs and screenshots.
  Never start a physical print as part of verification.
- Keep Pocket independently buildable. Coordinate server changes in their
  own repository and keep unreleased work out of public communications.
