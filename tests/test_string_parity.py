"""T-M5-020: every translatable English string has an Urdu one, with the same placeholders."""
import pathlib
import re
import unittest
import xml.etree.ElementTree as ET

RES = pathlib.Path(__file__).resolve().parents[1] / "app/android/app/src/main/res"
PLACEHOLDER = re.compile(r"%\d\$[sd]")


def strings(path):
    out = {}
    for e in ET.parse(path).getroot().iter("string"):
        if e.get("translatable") != "false":
            out[e.get("name")] = "".join(e.itertext())
    return out


class StringParityTest(unittest.TestCase):
    def test_urdu_covers_every_english_string(self):
        en, ur = strings(RES / "values/strings.xml"), strings(RES / "values-ur/strings.xml")
        self.assertEqual(sorted(set(en) - set(ur) - {"app_name"}), [])
        self.assertEqual(sorted(set(ur) - set(en)), [])

    def test_placeholders_match(self):
        en, ur = strings(RES / "values/strings.xml"), strings(RES / "values-ur/strings.xml")
        for k in set(en) & set(ur):
            self.assertEqual(sorted(PLACEHOLDER.findall(en[k])), sorted(PLACEHOLDER.findall(ur[k])), k)


if __name__ == "__main__":
    unittest.main()
