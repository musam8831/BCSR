# T-M5-020: hi-fi screens and en/ur microcopy (UX-01..05)

Owner AG-12. Reviewer AG-10 (safety copy). Status: **In Progress, first slice only.**

## What this slice delivers
| Item | State |
|---|---|
| Urdu draft for every UI string that fell back to English (69 strings, `values-ur/strings.xml`) | **Agent draft.** Not reviewed by a native speaker. |
| `tests/test_string_parity.py`: every translatable English string has an Urdu one with the same placeholders | Pass (runs in `governance-checks`) |
| RTL and a11y checklist (below) | Written; device items pending T-M5-014 |

## What is not done, and why
| Item | Blocked by |
|---|---|
| State words (`state_*` in en and ur) | The words must come from the interviews (T-M1-003, human). The current ones are placeholders. |
| Hi-fi screens (visual design) | Interview findings (T-M1-003); no design tool output exists in the repo. |
| Native-speaker check of all Urdu | A human Urdu checker (named in the continuity blockers). |
| Arabic (`ar`) | No `ar` resources exist; the SRS needs no `ar` UI string today. Ask before adding. |
| City names, quiet-hour labels | Not translated: city names are data, quiet hours are numeric. Revisit with interviews. |

Safety copy (SAF-01 §4) is unchanged and stays under the Project Lead's signature. The new Urdu for `notif_text` passes the TH-06 feeling-word check in `scripts/check_android_gates.py`.

## RTL and a11y checklist
| # | Check | How | State |
|---|---|---|---|
| 1 | Every English string has an Urdu one (key presence; this does not test that the device picks the `ur` locale) | `test_string_parity.py` | Pass |
| 2 | Placeholders (`%1$s`, `%2$d`) survive translation | `test_string_parity.py` | Pass |
| 3 | An item's title and translation follow the `ur` locale | `LibraryUiTest` (emulator, run 48961902455). It does not assert RTL direction or the font. | Pass for language only; RTL and font pending T-M5-014 |
| 4 | Mood and energy chips carry a description such as "Mood: 3 of 5" | `CheckInUiTest` finds and taps them by that description (emulator). The ends note (`scale_ends`) is shown but no test asserts it. | Pass for the description; ends note pending T-M5-014 |
| 5 | Touch targets are at least 48 dp | Chips use `widthIn(min = 48.dp)`; other controls use Material defaults | Pending T-M5-014 (device) |
| 6 | Layout mirrors in RTL (back, next, chips order) | Needs the Urdu locale on a device or emulator screenshot review | Pending T-M5-014 |
| 7 | Urdu text is not clipped at 200% font scale | Device check | Pending T-M5-014 |
| 8 | Latin tokens inside Urdu (`BCSR`, `DELETE`, `Usage Access`) read correctly with TalkBack | Device check with a native speaker | Pending native-speaker check |
| 9 | Safety help control reachable in one tap on every screen, in both languages | `SafetyUiTest`, gate script AC-SR-03 | Pass (English); Urdu run pending T-M5-014 |

## Risks
- `notif_body` promises no check-in "around Salah times". The Urdu uses `کے آس پاس` to match; AG-10 was unsure whether `کے دوران` (during) would narrow it. The native checker should confirm.
- `state_tired` and `state_angry` are nouns while their siblings are adjectives, `state_low` (`اداس`) is stronger than "Low", and `what_fits`, `mood` and `how_am_i` may drift from the English. All are placeholders or native-check items.
- Urdu nouns for feelings are gendered or loaded in places; the draft uses neutral forms (`فکرمند`, `تھکن`, `شکر گزار`) but only a native speaker can confirm tone.
- `delete_confirm2` asks for the Latin word `DELETE`, because the code compares that exact word. A native speaker should confirm this is clear in Urdu.
