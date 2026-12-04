#!/bin/bash
set -euo pipefail
mkdir -p ios/build/preview
DEVICE=$(xcrun simctl list devices available -j | python3 -c 'import json,sys; d=json.load(sys.stdin); print(next(x["udid"] for group in d["devices"].values() for x in group if x["name"].startswith("iPhone")))')
xcrun simctl boot "$DEVICE" || true
xcrun simctl bootstatus "$DEVICE" -b
xcodebuild -project ios/Campus.xcodeproj -scheme Campus -destination "platform=iOS Simulator,id=$DEVICE" -derivedDataPath ios/build/TestDerived CODE_SIGNING_ALLOWED=YES CODE_SIGN_IDENTITY=- build-for-testing
xcrun simctl install "$DEVICE" ios/build/TestDerived/Build/Products/Debug-iphonesimulator/Campus.app
xcrun simctl launch "$DEVICE" com.soap.huyuantong.ios
xcrun simctl io "$DEVICE" recordVideo --codec=h264 "$PWD/ios/build/preview/simulator.mp4" &
RECORDER=$!
finish_recording() {
  kill -INT "$RECORDER" 2>/dev/null || true
  wait "$RECORDER" || true
}
trap finish_recording EXIT
xcodebuild -project ios/Campus.xcodeproj -scheme Campus -destination "platform=iOS Simulator,id=$DEVICE" -derivedDataPath ios/build/TestDerived -parallel-testing-enabled NO -resultBundlePath ios/build/Tests.xcresult CODE_SIGNING_ALLOWED=YES CODE_SIGN_IDENTITY=- test-without-building 2>&1 | tee ios/build/test.log
xcrun simctl launch "$DEVICE" com.soap.huyuantong.ios
sleep 3
xcrun simctl io "$DEVICE" screenshot ios/build/preview/offline-timetable.png
