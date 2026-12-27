# Dictionaries for Tomesmith

Tomesmith shows the meaning of a word right in the book, without internet and without another app. It reads dictionaries in the format of StarDict. None is built in, so that you choose the languages.

## Adding one

1. Download a dictionary on your phone. Leave the archive as it is: ZIP, TAR.GZ, TAR.XZ and TAR.BZ2 all work, RAR and 7Z do not.
2. In Tomesmith open Settings, “Your dictionaries”, “Add a dictionary”, and choose the file. The files of an unpacked dictionary (`.ifo`, `.idx`, `.dict`, `.syn`) can be chosen all together.
3. In a book hold a finger on a word and choose “Look up”.

Tap a dictionary in the list to put it first or to delete it.

## Where to find free ones

- **[FreeDict](https://freedict.org/downloads/)**: many pairs of languages, among them English and Russian. Choose the version for StarDict.
- **[Dictionaries made from Wiktionary](https://github.com/Vuizur/Wiktionary-Dictionaries)**: more than 300 languages into English, among them Russian and Ukrainian. Choose the files that end with `stardict.tar.gz`. They know the forms of words, so “шёл” leads to “идти”.

These projects have nothing to do with Tomesmith, and every dictionary has its own license.

## Forms of words

A book says “children” or “заплакал”, and a dictionary often knows only “child” and “заплакать”. Tomesmith looks for the word as it is, then for the word that it is a form of. Some dictionaries bring a list of forms, and it helps all your other dictionaries too. For English there are rules and a list of irregular words in Tomesmith itself. When nothing is found, you see similar words, and they are called that.
