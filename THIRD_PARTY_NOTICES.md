# Third-party notices

## Tesseract4Android

The Android OCR wrapper and native Tesseract/Leptonica libraries are provided by
[Tesseract4Android](https://github.com/adaptech-cz/Tesseract4Android), licensed
under the Apache License 2.0. The dependency is resolved as
`cz.adaptech.tesseract4android:tesseract4android:4.9.0` from JitPack.

## Russian OCR language model

`rus.traineddata` is downloaded at build time from the official
[tesseract-ocr/tessdata_fast](https://github.com/tesseract-ocr/tessdata_fast)
repository. Consult that repository for its license and model provenance.
The model is bundled into the application assets; OCR itself runs locally.
