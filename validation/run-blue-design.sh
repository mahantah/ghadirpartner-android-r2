#!/usr/bin/env bash
set -eu
mkdir -p app/build/reports/blue
adb install -r app/build/outputs/apk/portal/debug/app-portal-debug.apk
adb install -r app/build/outputs/apk/androidTest/portal/debug/app-portal-debug-androidTest.apk
adb shell am instrument -w -e class ir.ghadirpartner.nativeapp.DesignFlowTest#invoicesOpenWithoutAnIssuedFilesEndpoint,ir.ghadirpartner.nativeapp.DesignFlowTest#otpRequestWithPersianDigits,ir.ghadirpartner.nativeapp.DesignFlowTest#loginAndOtpStayReachableWithKeyboardOnSmallPhone,ir.ghadirpartner.nativeapp.DesignFlowTest#drawerOpensSelectedDestinationAfterProfileVisit ir.ghadirpartner.portalapp.debug.test/androidx.test.runner.AndroidJUnitRunner > app/build/reports/blue/instrumentation.txt
cat app/build/reports/blue/instrumentation.txt
grep -Eq '^OK \([0-9]+ tests?\)' app/build/reports/blue/instrumentation.txt
for name in design-login design-otp design-home-day design-drawer; do
  adb exec-out run-as ir.ghadirpartner.portalapp.debug cat "files/$name.png" > "app/build/reports/blue/$name.png" || true
done
