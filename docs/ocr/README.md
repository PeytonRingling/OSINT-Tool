# Offline English OCR

The English model in `app/src/main/assets/tessdata/eng.traineddata` is the unmodified
[Tesseract fast English model](https://github.com/tesseract-ocr/tessdata_fast/blob/87416418657359cb625c412a48b6e1d6d41c29bd/eng.traineddata)
from revision `87416418657359cb625c412a48b6e1d6d41c29bd`. SHA-256 is
`7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2`.
See [Apache License 2.0](LICENSE).

[Tesseract4Android](https://github.com/adaptech-cz/Tesseract4Android/tree/4.9.0)
provides the Android binding for Tesseract and Leptonica. The JitPack repository
is restricted to this dependency group. No model download is required on the phone.

For a device check, open an encrypted case and import a synthetic image with two distinct lines.
Cover one line and extract text. Confirm that only the remaining line appears in the draft.
Save a PNG and confirm the covered text and original EXIF tags are absent.
Repeat with a two-page PDF and check that masks must be undone before switching pages.
