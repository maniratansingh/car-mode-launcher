#!/bin/zsh
# Downloads the Shizuku API libraries needed to build Car Mode into ./libs
set -e
cd "${0:A:h}"
mkdir -p libs dl
B=https://repo1.maven.org/maven2
for a in api provider aidl shared; do
  curl -sL -o "dl/$a.aar" "$B/dev/rikka/shizuku/$a/13.1.5/$a-13.1.5.aar"
  unzip -o -q "dl/$a.aar" classes.jar -d "dl/$a"
  cp "dl/$a/classes.jar" "libs/shizuku-$a.jar"
done
curl -sL -o libs/androidx-annotation.jar "https://dl.google.com/dl/android/maven2/androidx/annotation/annotation/1.3.0/annotation-1.3.0.jar"
rm -rf dl
echo "Shizuku API libraries ready in ./libs"
