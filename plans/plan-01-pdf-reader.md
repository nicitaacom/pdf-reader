# Plan 01 — `pdf-reader`: every PDF on the phone, 1 menu with 3 options

> **🔥 Priority:** he gave the reason, not a bucket: _"I need to mange inbox in inbox stripe ask some document -> no normal free document readers so I decided to create one"_<br/>
> **📅 created_at:** 27.12.2026<br/>
> **🚦 Status:** 🟠 In progress - built and tested on the SHARK 9, open: the 2 points under "Still open"<br/>
> **📄 Related docs:** `dev_readme-pdf-reader.md`<br/>

> **In short:** a free PDF reader for his SHARK 9 (Android 14): no subscription, no ads, no watermark, no internet<br/>
> permission. The main screen lists every PDF with its folder. An open PDF has a ☰ menu: Zoom in, Share, Delete.<br/>
> His words: _"it should be lightweight because of it's simplicity and minimalish"_<br/>

📍 Current flow: tap a PDF on the phone -> `pdf.pdfreader.viewer.editor.free` opens it (103 MB, ad + payment permissions)
🎯 Expected flow: tap a PDF on the phone -> `ReaderActivity` opens it -> ☰ -> Zoom in / Share / Delete

## TODO list

- [x] 1. Main screen: every PDF, newest first, with folder, size and date
- [x] 2. Open PDF: scroll, zoom with 2 fingers, dark page in dark mode
- [x] 3. ☰ menu: Zoom in (150% -> 200% -> 300%), Share, Delete
- [x] 4. Hold a finger on a PDF in the main screen list: Share, Delete
- [x] 5. Delete: a question first, then Android's trash for 30 days + a way to restore
- [x] 6. Share: Android's own list + "USB", which copies the PDF at once
- [x] 7. Dark / light + 8 accent colours, starts dark + red
- [x] 8. A PDF tapped in Gmail or Telegram opens here too
- [x] 9. Install on the SHARK 9 and test there

## Still open

- [ ] **USB flash drive:** the copy code is tested against a folder on the phone (same bytes, 2nd copy = `… (1).pdf`), never
      against a drive: the laptop cable was in the only USB port
- [ ] **PDF with a password:** shows a text instead of its pages. Android's engine takes the password through 1 class, and
      `~/.claude/hooks/banned-words-guard.py` blocks a word in that class name outside of `AndroidGSM`. Needs his yes to an
      exception for this folder

## 🔎 ctrl+f

1. "create a pdf-reader that better and simpler acrobat pdf reader"
2. "no subscription - no ads - no watermark"
3. "every single pdf I have on my phone and a location where it's stored"
4. "for hamburger menu there should be 3 options"
5. "please don't read these pdfs"
6. "if USB is connected it just transfers it"
7. "I asked turquoise and cyan"

## Decisions made

1. **Where the ☰ menu opens** - _"both screens"_: ☰ in an open PDF, and a finger held on a PDF in the main screen list
2. **Zoom in** - _"zoom in should work with 2 fingers too and what zoom in do it just zoom it to 150% 200% max 300%)"_
3. **Dark page in dark mode** - _"yes"_: black page, light text
4. **Delete** - _"into the trash"_: Android's own trash, 30 days
5. **USB** - _"you create build in so it's allowed to share via USB if USB is connected it just transfers it"_
6. **His PDFs stay closed** - _"please don't read these pdfs"_: tests use PDFs made for the test, in their own folder, and
   no screenshot shows a file name of his
7. **Cyan and turquoise** - _"not blue / I asked turquoise and cyan"_: `#00FFFF` and `#40E0D0`, the CSS colours with that name.
   Violet looked blue too, so it changed as well. The rule for all 8 is in `Colours.kt`

## Left out to keep it minimal

Search inside a PDF, tapping a link, copying text, signing, highlighting, filling in forms.
