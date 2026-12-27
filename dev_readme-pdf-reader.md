# pdf-reader — every PDF on the phone, 1 menu with 3 options

## 0. Why this exists

Stripe asks for a document by email -> it has to be opened on the phone -> the usual PDF readers come with ads, a
subscription or a watermark. His words: _"no normal free document readers so I decided to create one"_.<br/>

`pdf-reader` has no internet permission, so no ad can reach it and a PDF leaves the phone only through Share.

## Terminology

- **accent** — 1 of the 8 colours in `Colours.kt` (`enum class Accent`)
- **sharp layer** — the part of the PDF that is on the screen, rendered at the current zoom (`PdfPagesView.kt`)
- **trash** — Android's own trash: the file is renamed to `.trashed-<number>-<name>` in its folder, Android deletes it after 30 days
- **release build** — `pdf-reader`, the version for every day
- **debug build** — `pdf-reader test`, a 2nd icon that knows the folder `pdf-reader-test` only (section 7)

## 1. The files

All in `src/main/java/com/nicitaacom/pdfreader/`:

| file | what it does |
| ---- | ------------ |
| `MainActivity.kt` | the list, the 1st start without file access, the trash, the colours card |
| `ReaderActivity.kt` | 1 open PDF: header, ☰ menu, error texts |
| `PdfPagesView.kt` | scrolls, zooms and renders the pages |
| `PdfFiles.kt` | finds the PDFs, moves 1 into the trash, restores it |
| `ShareAndDelete.kt` | Share and the delete question, the same code for both menus |
| `UsbActivity.kt` | copies the PDF onto a USB flash drive |
| `Colours.kt` | every colour on the screen, the choice is saved on the phone |
| `Card.kt`, `Views.kt` | the rounded card (menu, questions, colours) and the small view helpers |

There is no layout XML: Kotlin makes the views and each one takes its colour from `Colours.kt`.<br/>
Libraries: `androidx.activity` and `androidx.core`, nothing else. The release build is 0.2 MB.

## 2. Main screen

`MainActivity.onResume()` -> `PdfFiles.selectAll()` -> every PDF, newest first, with folder, size and date.

- **Walks the folders**, so the list is what is on the phone at that moment, hidden folders and folders with a `.nomedia` file
  included
- **All files access** (`MANAGE_EXTERNAL_STORAGE`) is the only permission. Without it the screen shows the button "Open the
  switch". Once it is on, `restart()` starts `pdf-reader` again: Android opens a USB flash drive only to a process that
  started with the access
- **Not in the list:** PDFs in `Android/data` and `Android/obb`. Android closes these 2 folders to every other Android app
- **A finger held on a PDF** shows Share and Delete

## 3. Open PDF

Android's own PDF engine (`PdfRendererPreV`) renders the pages. It is part of a Google Play system update for Android 14
(S extension 13 or higher), so `pdf-reader` brings no PDF library.

- **100%** = the page is as wide as the screen. 2 fingers zoom from 100% to 300%
- **☰ Zoom in:** 150% -> 200% -> 300%, after that the same line is "Zoom out 100%"
- **Double tap:** 200% and back
- **The round label** at the right edge shows the page, a finger can drag it through a long PDF
- **Dark mode:** white paper turns black, black text turns white, colours keep their hue (`DARK_PAGE`)
- **Memory:** only the pages near the screen are kept, a passed page is freed at once

A PDF tapped in Gmail or Telegram comes as a `content://` address. It is copied into `files/opened/`, shown, and the copy is
deleted when the PDF is closed. A copy that was shared stays for a day, because Bluetooth reads it only after the other phone
has accepted. Delete in the ☰ menu then only explains that the PDF has to be deleted in that other Android app.

## 4. Delete and restore

☰ -> Delete -> question -> `PdfFiles.moveToTrash()`. The 🗑 button is on the main screen only while the trash holds a PDF:
🗑 -> tap a PDF -> Restore -> it is back in its folder.

## 5. Share and USB

Share opens Android's own list (Telegram, Bluetooth, Gmail …) with 1 more entry, `pdf-reader` / `USB`:

| what is in the USB port | what `UsbActivity` does |
| ----------------------- | ----------------------- |
| a flash drive | copies the PDF at once. Same name on the drive already -> `invoice (1).pdf` |
| nothing | waits, then copies as soon as Android has read the drive |
| a cable to a computer | explains Android's "File transfer": the computer has to take the file, no Android app can send it there |
| a drive that Android does not read | explains that it has to be FAT32 or exFAT |

"You can take it out now" comes after `sync()`, when the last byte is on the drive.

## 6. Colours

Starts dark + red. The button at the top right of the main screen changes both.

**The rule: a colour has to look like its name, in both modes.** Cyan and turquoise are the CSS colours with that name. A
cyan of `#18CFFF` was wrong, his words: _"not blue / I asked turquoise and cyan"_. So there is 1 shade per name, never a
darker one for light mode: there the icon is dark and the tile behind it shows the accent.

## 7. Build, install, test

```bash
./gradlew assembleRelease
adb install -r build/outputs/apk/release/pdf-reader-release.apk
```

- **The key:** both builds are signed with `~/.config/.android/debug.keystore` of this laptop. Android installs an update
  only with the same key. The key is lost -> uninstall `pdf-reader`, then install it again: the PDFs stay, only the colours start
  from dark + red
- **The debug build** (`./gradlew assembleDebug`) lists the folder `pdf-reader-test` only. His words: _"please don't read
  these pdfs"_, so a test uses PDFs made for the test and no screenshot shows a file name of his

## 8. Left out to keep it minimal

Search inside a PDF, tapping a link, copying text, signing, highlighting, filling in forms. A PDF with a password shows a
text instead of its pages.
