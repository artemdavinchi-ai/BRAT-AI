# BRAT AI — Glass Edition assets

## Main-screen background portrait

When the portrait is ready, add it to the repository at:

`app/src/main/res/drawable-nodpi/glebasos_background.jpg`

The app looks up the drawable by resource name at runtime. The image is optional:
- if the file is present, it is used as the main-screen background;
- if it is absent, the dark gradient background remains active and the app still builds.

Recommended source image:
- portrait orientation;
- ideally 1080 × 2400 px or larger;
- JPG or PNG;
- keep the face/important subject near the center, because the image is cropped to fill different screen sizes.

No Kotlin changes are needed after adding the image. A new APK build is enough.
