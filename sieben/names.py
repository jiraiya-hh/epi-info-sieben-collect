#!/usr/bin/env python3
"""Write our app's name over ODK's in every language.

ODK's own text files stay as they are, so that their updates merge without
conflicts. A text in collect_app wins over the same text in the strings module,
so our versions go there, in sieben_names.xml. Run this after every merge:

    python3 sieben/names.py
"""

import re
import sys
from pathlib import Path

NAME = "EpiInfoSieben Collect"
ROOT = Path(__file__).resolve().parent.parent
FROM = ROOT / "strings/src/main/res"
TO = ROOT / "collect_app/src/main/res"
STRING = re.compile(r'<string name="(\w+)"[^>]*>(.*?)</string>', re.S)
# these say ODK alone, but mean the app
APP_ONLY = {"geo_exit_warning"}
# these are about ODK itself: its licence asks us to keep the credit
CREDIT = {"tell_your_friends", "tell_your_friends_msg", "leave_a_review_msg"}


# there is one way to keep a record, so "draft" has no meaning for the person
SAVE = {"save_as_draft": "save", "save_all_answers": "save", "form_saved_as_draft": "form_saved"}

# the same in whole sentences; other languages keep ODK's words until someone translates ours
ENGLISH = {
    "review_data": "Records to send",
    "edit_data": "See or correct",
    "save_explanation": "You can correct this record until you send it.",
    "save_explanation_with_last_saved": r"\'Last saved on\' EEE, MMM dd, yyyy \'at\' HH:mm\'. Save to keep your changes.\'",
    "empty_list_of_drafts_title": "No records to send",
    "empty_list_of_drafts_subtitle": "The records you save appear here",
}


def ours(name, text, others):
    """The text with our name, or None if it can stay. others: all texts of the language."""
    if name in SAVE:
        return others.get(SAVE[name])
    if name == "collect_app_name":
        return NAME
    if name in CREDIT:
        return None
    new = text.replace("ODK Collect", NAME)
    if name in APP_ONLY and new == text:
        new = re.sub(r"\bODK\b", NAME, text)
    return new if new != text else None


def texts_in(folder):
    """All texts of one language, by name."""
    texts = {}
    for file in sorted(folder.glob("*.xml")):
        texts.update(STRING.findall(file.read_text(encoding="utf-8")))
    return texts


def write(folder, new):
    target = TO / folder / "sieben_names.xml"
    if not new:
        target.unlink(missing_ok=True)
        return
    lines = []
    for name, text in new.items():
        fixed = ' translatable="false"' if name == "collect_app_name" else ""
        lines.append(f'    <string name="{name}"{fixed}>{text}</string>\n')
    target.parent.mkdir(exist_ok=True)
    head = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Made by sieben/names.py -->\n'
    target.write_text(head + "<resources>\n" + "".join(lines) + "</resources>\n", encoding="utf-8")


def main():
    english = texts_in(FROM / "values")
    changed = {}
    for folder in sorted(FROM.glob("values-*")):
        texts = texts_in(folder)
        new = {name: ours(name, text, texts) for name, text in texts.items() if name in english}
        changed[folder.name] = {name: text for name, text in new.items() if text is not None}

    # a text that we change in any language needs its English one beside it, changed or not
    needed = {name for new in changed.values() for name in new}
    changed["values"] = {}
    for name, text in english.items():
        new = ENGLISH.get(name, ours(name, text, english))
        if new is None and name in needed:
            new = re.sub(r"\b(ODK )?Collect\b", NAME, text)
        if new is not None:
            changed["values"][name] = new

    for folder, new in changed.items():
        write(folder, new)
    count = sum(map(len, changed.values()))
    print(f"{count} texts are ours")
    return 0 if count else 1


if __name__ == "__main__":
    sys.exit(main())
