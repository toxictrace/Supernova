# Blood swipe classifier

This package is the first migrated subsystem in the Supernova Blood port.

- `classifier.blood` contains the home-screen swipe classifier and JNI exports.
- `package.blood` pins Blood v0.0.30 and declares the JNI export symbols.
- The Kotlin classifier remains the behavior reference and fallback.

Build from this directory with:

```sh
blood check
blood test
blood build --target android-arm64 --emit cdylib -o libblood_swipe.so
```

The Android Gradle build invokes the final command and packages the result under `arm64-v8a`.