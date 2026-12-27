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


def ours(name, text):
    """The text with our name, or None if it can stay."""
    if name == "collect_app_name":
        return NAME
    if name in CREDIT:
        return None
    new = text.replace("ODK Collect", NAME)
    if name in APP_ONLY and new == text:
        new = re.sub(r"\bODK\b", NAME, text)
    return new if new != text else None


def main():
    count = 0
    for folder in sorted(FROM.glob("values*")):
        lines = []
        for file in sorted(folder.glob("*.xml")):
            for name, text in STRING.findall(file.read_text(encoding="utf-8")):
                new = ours(name, text)
                if new is not None:
                    fixed = ' translatable="false"' if name == "collect_app_name" else ""
                    lines.append(f'    <string name="{name}"{fixed}>{new}</string>\n')
        target = TO / folder.name / "sieben_names.xml"
        if lines:
            target.parent.mkdir(exist_ok=True)
            head = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Made by sieben/names.py -->\n'
            body = head + "<resources>\n" + "".join(lines) + "</resources>\n"
            target.write_text(body, encoding="utf-8")
            count += len(lines)
        elif target.exists():
            target.unlink()
    print(f"{count} texts carry the name {NAME}")
    return 0 if count else 1


if __name__ == "__main__":
    sys.exit(main())
