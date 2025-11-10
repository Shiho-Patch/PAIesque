#!/bin/bash
echo "=== Building F-Droid Compatible APK ==="

# Check if passwords are set
if [ -z "$STORE_PASSWORD" ] || [ -z "$KEY_PASSWORD" ]; then
    echo "ERROR: Please set STORE_PASSWORD and KEY_PASSWORD environment variables"
    echo "Example: export STORE_PASSWORD=xxx KEY_PASSWORD=xxx"
    exit 1
fi

# Clean build
echo "1. Building unsigned APK..."
./gradlew clean assembleRelease

# Use the reliable extraction method
echo "2. Creating clean APK..."
rm -rf temp-fdroid
mkdir -p temp-fdroid

# Extract the APK
unzip -q app/build/outputs/apk/release/app-release-unsigned.apk -d temp-fdroid/

# Remove ALL metadata files (MANIFEST.MF will be created during signing)
echo "3. Removing metadata files..."
rm -rf temp-fdroid/META-INF/

# Re-package
echo "4. Re-packaging cleaned APK..."
cd temp-fdroid/
zip -r ../paiesque-fdroid-unsigned.apk . > /dev/null 2>&1
cd ..

# Verify the unsigned APK was created
if [ ! -f "paiesque-fdroid-unsigned.apk" ]; then
    echo "ERROR: Failed to create paiesque-fdroid-unsigned.apk"
    exit 1
fi

# Sign the cleaned APK
echo "5. Signing APK..."
apksigner sign \
  --ks paiesque.keystore \
  --ks-key-alias paiesque \
  --ks-pass "env:STORE_PASSWORD" \
  --key-pass "env:KEY_PASSWORD" \
  --out paiesque-fdroid.apk \
  paiesque-fdroid-unsigned.apk

# Cleanup
echo "6. Cleaning up..."
rm -rf temp-fdroid/ paiesque-fdroid-unsigned.apk
echo "6a. Cleaning up signature files..."
rm -f paiesque-fdroid.apk.idsig

# Verify
echo "7. Verifying final APK..."
if [ -f "paiesque-fdroid.apk" ]; then
    echo "META-INF contents:"
    unzip -l paiesque-fdroid.apk | grep META-INF
    echo "APK size: $(du -h paiesque-fdroid.apk | cut -f1)"
    echo "=== SUCCESS: paiesque-fdroid.apk is ready for F-Droid ==="
else
    echo "ERROR: Failed to create final APK"
    exit 1
fi
