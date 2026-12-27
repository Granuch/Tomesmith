# Helping with Tomesmith

Tomesmith is made by one person in their free time. Help is welcome, and an answer may take a few days.

## Mistakes and ideas

[Open an issue](https://github.com/Granuch/Tomesmith/issues/new/choose). It does not have to be long, and English does not have to be perfect.

Security problems are the exception: see [SECURITY.md](SECURITY.md).

## Code

1. **Talk first.** For anything bigger than a small fix, open an issue before you write it. Not every good idea fits, and it would be a pity about your work. What Tomesmith does not want: advertising, accounts, tracking, goals and streaks.
2. **Build and test.** [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) tells how. `./gradlew assembleDebug lintDebug testDebugUnitTest` has to pass.
3. **Open a pull request** to `master`. Its checks start after a look at the change, because it comes from outside. They take about 20 minutes.

A few rules that save time:

- One change for each pull request. An update of a library is a change of its own.
- A mistake that is fixed gets a test that fails without the fix.
- A change of the database needs a new migration. One that was released is never edited, because nobody may lose their reading history.
- All text of the interface stands in `strings.xml`, in English.
- What a reader notices gets a line in `CHANGELOG.md` under "Unreleased", in words for readers.
- Never add books under copyright, also not as test files. The tests make their own.

Your contribution is under the same license as Tomesmith, the [GNU General Public License, version 3](LICENSE).
