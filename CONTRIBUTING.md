# Contributing to OwnBridge

Thank you for helping. OwnBridge is a small project that wants a few good collaborators.

## Sign off every commit (DCO)

Every commit must carry a sign-off line, which you add with `git commit -s`:

    Signed-off-by: Your Name <you@example.com>

The line means you agree to the Developer Certificate of Origin 1.1 (https://developercertificate.org):
in short, that you wrote the change or have the right to submit it under the project's licence.
There is nothing else to sign. Contributions are licensed under Apache 2.0, the same as the rest of the code.

## If you used AI

- An AI cannot make this promise, so a person must. Check the work before you sign it off, and be ready to explain it.
- Name the tool on its own line, for example `Assisted-by: Claude`.
- Most of this project's code is written with Claude. Claude adds the maintainer's sign-off for him, marked "p.p.",
  and he confirms it by merging.

## Before you start

- **Your employer:** if your employer might own what you write (many contracts say so), get their written OK first.
- **Your work only:** contribute your own work, or work under a compatible licence, and keep its notices.
- **Big changes:** open an issue first, so we can agree the shape before you spend the time.

## Code standard

- Write so an experienced human coder can follow it. Plain names, short methods, comments that say why.
- Small pull requests, one job each.
- Tests for every major new feature, and for anything that touches storage, permissions or the network.
  The README says how to run them.
- No new permission without saying why in the pull request. `permissions.txt` lists the ones the app holds,
  and the build fails if the manifest asks for anything else.

## Builds

Pull request builds are signed with a throwaway key and cannot install over the official app.
Only the project's signing job, on `main` or a release tag and after the maintainer approves it, uses the real key.

## Security

Do not report vulnerabilities in public issues. See [SECURITY.md](SECURITY.md).

## Names

See [NOTICE](NOTICE) on the OwnBridge name.
