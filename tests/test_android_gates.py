"""T-M5-013: each static gate fails on a bad input and passes on the real app (incl. AG-16 round-1 findings)."""
import pathlib
import sys
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
import check_android_gates as g  # noqa: E402

GOOD = """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
  <uses-permission android:name="android.permission.POST_NOTIFICATIONS"/>
  <application android:allowBackup="false" android:dataExtractionRules="@xml/data_extraction_rules"/>
</manifest>"""
SAF = g.SAF01.read_text(encoding="utf-8")
EN = g.strings(g.APP / "res/values/strings.xml")
UR = g.strings(g.APP / "res/values-ur/strings.xml")
SRC = (g.APP / "java/org/pide/bcsr/MainActivity.kt").read_text(encoding="utf-8")
CHK = (g.APP / "java/org/pide/bcsr/CheckIns.kt").read_text(encoding="utf-8")
SENS = {p.relative_to(g.SENSING).as_posix(): p.read_text(encoding="utf-8") for p in sorted(g.SENSING.rglob("*.kt"))}
APPKT = {g.MAIN_ACTIVITY: SRC, "main/java/org/pide/bcsr/CheckIns.kt": CHK}


class AndroidGatesTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()

    def tearDown(self):
        self.tmp.cleanup()

    def xml(self, text):
        p = pathlib.Path(self.tmp.name) / f"m{len(list(pathlib.Path(self.tmp.name).iterdir()))}.xml"
        p.write_text(text, encoding="utf-8")
        return p

    def test_real_app_passes(self):
        self.assertEqual(g.main([]), 0)

    def test_good_manifest_passes(self):
        self.assertEqual(g.manifest_failures(self.xml(GOOD)), [])

    def test_forbidden_permissions_fail(self):
        for perm in ("android.permission.INTERNET", "android.permission.ACCESS_FINE_LOCATION", "android.permission.READ_SMS"):
            bad = GOOD.replace("android.permission.POST_NOTIFICATIONS", perm)
            self.assertTrue(any(perm in f for f in g.manifest_failures(self.xml(bad))), perm)

    def test_sdk23_permission_tag_is_scanned(self):
        # AG-16 major 3
        bad = GOOD.replace("<uses-permission ", '<uses-permission-sdk-23 android:name="android.permission.INTERNET"/>\n  <uses-permission ')
        self.assertTrue(any("uses-permission-sdk-23" in f for f in g.manifest_failures(self.xml(bad))))

    def test_forbidden_bindings_fail(self):
        for binding in ("BIND_ACCESSIBILITY_SERVICE", "BIND_NOTIFICATION_LISTENER_SERVICE"):
            bad = GOOD.replace("/>\n</manifest>", f'><service android:name=".X" android:permission="android.permission.{binding}"/></application>\n</manifest>')
            self.assertTrue(any(binding in f for f in g.manifest_failures(self.xml(bad))), binding)

    def test_backup_and_extraction_rules(self):
        self.assertTrue(g.manifest_failures(self.xml(GOOD.replace('allowBackup="false"', 'allowBackup="true"'))))
        self.assertTrue(g.manifest_failures(self.xml(GOOD.replace(' android:dataExtractionRules="@xml/data_extraction_rules"', ""))))
        self.assertEqual(g.extraction_failures(g.APP / "res/xml/data_extraction_rules.xml"), [])
        weak = self.xml("<data-extraction-rules><cloud-backup><exclude domain='root'/></cloud-backup></data-extraction-rules>")
        self.assertEqual(len(g.extraction_failures(weak)), 2)

    def test_safety_copy_matches_signed_version(self):
        self.assertEqual(g.copy_failures(SAF, EN, UR), [])

    def test_string_drift_and_forbidden_wording_fail(self):
        fails = g.copy_failures(SAF, dict(EN, safety_heading="Just pray more."), UR)
        self.assertTrue(any("safety_heading" in f and "differs" in f for f in fails))
        self.assertTrue(any("forbids" in f for f in fails))
        self.assertTrue(any("ur:" in f and "forbids" in f for f in g.copy_failures(SAF, EN, dict(UR, safety_body="کمزور ایمان"))))

    def test_editing_saf01_without_resigning_fails(self):
        # AG-16 major 1: doc and strings changed together must still fail until re-signed
        edited = SAF.replace("I'm safe for now", "I am fine")
        fails = g.copy_failures(edited, dict(EN, safe_for_now="I am fine"), UR)
        self.assertTrue(any("re-sign" in f for f in fails))

    def test_table_shape_change_cannot_silently_pass(self):
        # AG-16 major 1: a reshaped table must not yield zero comparisons
        reshaped = SAF.replace("| Element | English | Urdu |", "| Element | English | Urdu | Note |")
        reshaped = "\n".join(l + " x |" if l.startswith("| ") and "Element" not in l and "---" not in l and "## 4" in reshaped.split(l)[0][-2000:] + "## 4" else l for l in reshaped.splitlines())
        fails = g.copy_failures(reshaped, EN, UR, signed_hash=g.copy_hash(reshaped))
        self.assertTrue(any("missing elements" in f for f in fails))

    def test_not_medical_checked_per_screen(self):
        # AG-16 major 2: removing it from the safety screen alone must fail, even if it stays elsewhere
        body = g.composable_body(SRC, "SafetyScreen")
        stripped = SRC.replace(body, body.replace("R.string.not_medical", "R.string.app_name"))
        fails = g.ui_failures(EN, UR, stripped, CHK)
        self.assertEqual(fails, ["screen SafetyScreen does not show not_medical (AC-SR-02)"])
        commented = SRC.replace(body, body.replace("Text(stringResource(R.string.not_medical)", "// Text(stringResource(R.string.not_medical)"))
        self.assertTrue(g.ui_failures(EN, UR, commented, CHK))
        block = SRC.replace(body, body.replace("Text(stringResource(R.string.not_medical)", "/* Text(stringResource(R.string.not_medical) */ Text(\"x\""))
        self.assertTrue(g.ui_failures(EN, UR, block, CHK))  # AG-16 round 2: block comments

    def test_tanzil_attribution_required(self):
        body = g.composable_body(SRC, "About")
        self.assertIsNotNone(body)
        self.assertTrue(g.ui_failures(EN, UR, SRC.replace(body, body.replace("R.string.credit_tanzil", "R.string.app_name")), CHK))
        self.assertTrue(g.ui_failures(dict(EN, credit_tanzil="Thanks"), UR, SRC, CHK))
        # AG-16: copyright notice and licence are required, not just the name and link
        self.assertTrue(any("copyright notice" in f for f in g.ui_failures(dict(EN, tanzil_notice="Tanzil Quran Text"), UR, SRC, CHK)))
        no_notice = SRC.replace(body, body.replace("R.string.tanzil_notice", "R.string.app_name"))
        self.assertTrue(any("copyright notice" in f for f in g.ui_failures(EN, UR, no_notice, CHK)))
        # the link must be the real call, not just a label
        no_link = SRC.replace(body, body.replace('Uri.parse("https://tanzil.net")', 'Uri.parse("https://example.org")'))
        self.assertTrue(any("attribution and link" in f for f in g.ui_failures(EN, UR, no_link, CHK)))
        # reachable from Home
        self.assertTrue(any("reachable" in f for f in g.ui_failures(EN, UR, SRC.replace("go(Screen.About)", "go(Screen.Home)"), CHK)))

    def test_safety_opens_only_from_explicit_controls(self):
        # AC-SR-03 (AG-16 on PR #29: indirect refs, other files, intents, missing entries, label elsewhere)
        def fails(main=SRC, chk=CHK, **extra):
            return [f for f in g.source_failures({g.MAIN_ACTIVITY: main, "main/java/org/pide/bcsr/CheckIns.kt": chk, **extra}) if "AC-SR-03" in f]
        self.assertEqual(g.source_failures({g.MAIN_ACTIVITY: SRC, "main/java/org/pide/bcsr/CheckIns.kt": CHK}), [])
        disp = "Screen.Safety -> SafetyScreen(c, go)"
        need = "Button({ go(Screen.Safety) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.need_help)) }"
        self.assertTrue(fails(SRC.replace(disp, disp + "\n            else -> go(if (x) Screen.Safety else Screen.Home)")))
        self.assertTrue(fails(SRC.replace(disp, disp + "\n            else -> { val s = Screen.Safety; go(s) }")))
        self.assertTrue(fails(**{"Other.kt": "fun f(go: (Screen) -> Unit) = go(Screen.Safety)"}))
        self.assertTrue(fails(chk=CHK + '\nval i = Intent().putExtra("open_safety", true)'))
        self.assertTrue(fails(SRC.replace(need, "")))  # an entry removed
        self.assertTrue(fails(SRC.replace(need, need.replace("need_help", "app_name"))))
        self.assertTrue(fails(SRC.replace(need, need.replace("R.string.need_help))", "R.string.app_name)); Text(stringResource(R.string.need_help))"))))
        self.assertTrue(fails(SRC.replace("Screen.Safety", "Screen.Help")))  # renamed: no entries found
        # R-2 guard is allowed only as the exact hide-on-safety line, never as a way in
        self.assertTrue(fails(SRC.replace("if (screen != Screen.Safety)", "if (screen == Screen.Safety)")))
        # AG-16 round 2: a direct call to the composable, and the dispatch in a second MainActivity.kt
        self.assertTrue(fails(SRC.replace(need, need + "\n    if (autoCrisis) SafetyScreen(c, go)")))
        self.assertTrue(fails(SRC.replace(need, need + "\n    if (autoCrisis) SafetyScreen (c, go)")))  # AG-16 round 3
        self.assertTrue(fails(SRC.replace(need, need + "\n    val f = ::SafetyScreen")))
        self.assertTrue(fails(**{"debug/java/x/MainActivity.kt": "            Screen.Safety -> SafetyScreen(c, go)"}))
        self.assertTrue(any("AC-PR-01" in f for f in g.source_failures({"X.kt": "val m = getSystemService(MediaProjectionManager::class.java)"})))

    def test_helplines_on_safety_and_locked_screens(self):
        # T-M5-025: helplines stay reachable when the store cannot be opened
        for screen in ("SafetyScreen", "Locked"):
            body = g.composable_body(SRC, screen)
            gone = SRC.replace(body, body.replace("HelplineButtons()", "Spacer(Modifier)"))
            self.assertIn(f"screen {screen} must show HelplineButtons() (AC-SR-01)", g.ui_failures(EN, UR, gone, CHK))
        body = g.composable_body(SRC, "HelplineButtons")  # AG-16 on PR #31: an emptied helper must fail too
        for part in ("R.string.call_emergency", "R.string.talk_to", "Intent.ACTION_DIAL"):
            emptied = SRC.replace(body, body.replace(part, "R.string.app_name"))
            self.assertTrue(any("HelplineButtons must dial" in f for f in g.ui_failures(EN, UR, emptied, CHK)), part)

    def test_help_comes_before_safe_and_dua(self):
        # AG-10 R-13: moving the du'a or "safe for now" above the helplines fails
        body = g.composable_body(SRC, "SafetyScreen")
        moved = SRC.replace(body, body.replace("    HelplineButtons()\n", "", 1).replace(
            "    Text(stringResource(R.string.not_medical)", "    HelplineButtons()\n    Text(stringResource(R.string.not_medical)", 1))
        self.assertNotEqual(moved, SRC)
        self.assertTrue(any("before safe_for_now" in f for f in g.ui_failures(EN, UR, moved, CHK)))
        self.assertFalse(any("before safe_for_now" in f for f in g.ui_failures(EN, UR, SRC, CHK)))
        # AG-16 on PR #36: a conditional call, or no signed "safe for now" control, fails too
        cond = SRC.replace(body, body.replace("    HelplineButtons()\n", "    if (safe) HelplineButtons()\n", 1))
        self.assertTrue(any("before safe_for_now" in f for f in g.ui_failures(EN, UR, cond, CHK)))
        nosafe = SRC.replace(body, body.replace("R.string.safe_for_now", "R.string.back"))
        self.assertTrue(any("before safe_for_now" in f for f in g.ui_failures(EN, UR, nosafe, CHK)))
        # emergency before mental-health inside HelplineButtons
        hb = g.composable_body(SRC, "HelplineButtons")
        swapped = SRC.replace(hb, hb.replace("Purpose.EMERGENCY", "Purpose.TMP").replace("Purpose.MENTAL_HEALTH", "Purpose.EMERGENCY").replace("Purpose.TMP", "Purpose.MENTAL_HEALTH"))
        self.assertTrue(any("emergency number before" in f for f in g.ui_failures(EN, UR, swapped, CHK)))

    def test_sensing_gates(self):
        # T-M5-013: sensing stores hash + category only, FR-05 stays off, no location, disclosure first
        self.assertEqual(g.sensing_failures(SENS, APPKT, SRC), [])
        col = next(n for n in SENS if n.endswith("SensingCollector.kt"))
        g2 = next(n for n in SENS if n.endswith("G2Signals.kt"))

        def fails(sens=None, app=None, main=SRC):
            return g.sensing_failures(sens or SENS, app or APPKT, main)

        on = dict(SENS, **{g2: SENS[g2].replace("NOTIFICATION_COUNTS = false", "NOTIFICATION_COUNTS = true")})
        self.assertTrue(any("NOTIFICATION_COUNTS" in f for f in fails(on)))
        raw = dict(SENS, **{col: SENS[col].replace("packageHash(e.packageName, salt)", "e.packageName")})
        self.assertTrue(any("raw package name" in f for f in fails(raw)))
        extra = dict(SENS, **{col: SENS[col].replace('"package_hash", "category"', '"package_hash", "category", "package_name"')})
        self.assertTrue(any("usage_event written with columns" in f for f in fails(extra)))
        loc = dict(SENS, **{col: SENS[col].replace('"unlock_count" to', '"home_lat" to 0.0,\n            "unlock_count" to')})
        self.assertTrue(any("names a location" in f for f in fails(loc)))
        gps = dict(SENS, **{col: SENS[col] + "\nval m = ctx.getSystemService(LocationManager::class.java)"})
        self.assertTrue(any("location API" in f for f in fails(gps)))
        nl = dict(APPKT, **{"main/java/org/pide/bcsr/X.kt": "class X : NotificationListenerService()"})
        self.assertTrue(any("NotificationListenerService" in f for f in fails(app=nl)))
        # disclosure must come first, and the settings hand-off only from onboarding
        body = g.composable_body(SRC, "Onboarding")
        early = SRC.replace(body, body.replace("Title(stringResource(R.string.usage_title))", "Title(stringResource(R.string.app_name))"))
        self.assertTrue(any("usage_title and usage_body before" in f for f in fails(main=early, app=dict(APPKT, **{g.MAIN_ACTIVITY: early}))))
        stray = dict(APPKT, **{"main/java/org/pide/bcsr/Y.kt": "fun y(c: Context) = c.startActivity(usageAccessSettingsIntent())"})
        self.assertTrue(any("outside the onboarding" in f for f in fails(app=stray)))

    def test_notification_rules(self):
        self.assertEqual(g.ui_failures(EN, UR, SRC, CHK), [])
        self.assertTrue(g.ui_failures(dict(EN, notif_text="Feeling stressed?"), UR, SRC, CHK))
        self.assertTrue(g.ui_failures(EN, dict(UR, notif_text="کیا آپ پریشان ہیں؟"), SRC, CHK))
        self.assertTrue(g.ui_failures(EN, UR, SRC, CHK.replace("VISIBILITY_PRIVATE", "VISIBILITY_PUBLIC")))
        # AG-16 round 2: a comment mentioning it must not count once the real call is gone
        gone = CHK.replace(".setVisibility(NotificationCompat.VISIBILITY_PRIVATE)", "// .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)")
        self.assertTrue(g.ui_failures(EN, UR, SRC, gone))


if __name__ == "__main__":
    unittest.main()
