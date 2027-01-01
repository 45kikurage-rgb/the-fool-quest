#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${WIDGET_JAVAC:=javac}"
mkdir -p build/test
"$WIDGET_JAVAC" --release 8 -encoding UTF-8 -d build/test app/src/main/java/com/aruno/foolquest/widget/next/RevenueMath.java app/src/main/java/com/aruno/foolquest/widget/next/WidgetLayout.java tests/RevenueMathTest.java app/src/main/java/com/aruno/foolquest/widget/next/WidgetSpacing.java tests/WidgetSpacingTest.java app/src/main/java/com/aruno/foolquest/widget/next/RevenueHttp.java app/src/main/java/com/aruno/foolquest/widget/next/RevenueFailure.java tests/RevenueHttpTest.java
java -cp build/test WidgetSpacingTest
"$WIDGET_JAVAC" --release 8 -encoding UTF-8 -d build/test app/src/main/java/com/aruno/foolquest/widget/next/CalendarDateMath.java tests/CalendarDateMathTest.java
java -cp build/test CalendarDateMathTest
"$WIDGET_JAVAC" --release 8 -encoding UTF-8 -classpath build/test -d build/test app/src/main/java/com/aruno/foolquest/widget/next/VatonRevenueCsv.java tests/VatonRevenueCsvTest.java
java -cp build/test com.aruno.foolquest.widget.next.VatonRevenueCsvTest
"$WIDGET_JAVAC" --release 8 -encoding UTF-8 -classpath build/test -d build/test app/src/main/java/com/aruno/foolquest/widget/next/PayFetchPolicy.java tests/PayFetchPolicyTest.java
java -cp build/test com.aruno.foolquest.widget.next.PayFetchPolicyTest
"$WIDGET_JAVAC" --release 8 -encoding UTF-8 -d build/test app/src/main/java/com/aruno/foolquest/widget/next/RevenueMath.java app/src/main/java/com/aruno/foolquest/widget/next/CalendarAmountFormatter.java tests/CalendarAmountFormatterTest.java
java -cp build/test CalendarAmountFormatterTest
java -cp build/test RevenueMathTest
java -cp build/test com.aruno.foolquest.widget.next.RevenueHttpTest
node --test tests/export.test.cjs tests/pay-history-fetch.test.cjs

# Item 6-2: the extended suite that CI used to inline in its YAML also runs
# from here, so one command reproduces the whole verification locally.
# It activates when the Android SDK locations are set:
#   ANDROID_JAR=<platform android.jar> ANDROID_BUILD_TOOLS=<build-tools dir>
# Without them, only the fast JVM/Node checks above run.
if [[ -n "${ANDROID_JAR:-}" && -n "${ANDROID_BUILD_TOOLS:-}" ]]; then
  if [[ -z "${SIGNING_STORE:-}" ]]; then
    # Mirror CI: a throwaway keystore for local verification builds only.
    export SIGNING_STORE="$PWD/build/ci-test.jks"
    export SIGNING_STORE_PASSWORD="ci-test-only"
    if [[ ! -f "$SIGNING_STORE" ]]; then
      keytool -genkeypair -keystore "$SIGNING_STORE" -storepass:env SIGNING_STORE_PASSWORD -keypass:env SIGNING_STORE_PASSWORD -alias foolquestwidget -keyalg RSA -keysize 2048 -validity 2 -dname 'CN=CI TEST ONLY'
    fi
  fi
  bash scripts/build.sh
  bash scripts/build-android-tests.sh
  mkdir -p build/deps
  if [[ ! -f build/deps/json.jar ]]; then
    curl -fsSL https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar -o build/deps/json.jar
  fi
  echo '3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  build/deps/json.jar' | sha256sum -c
  "$WIDGET_JAVAC" --release 8 -encoding UTF-8 -classpath "build/classes:build/deps/json.jar:$ANDROID_JAR" -d build/test tests/BackupFormatTest.java
  java -cp "build/test:build/classes:build/deps/json.jar:$ANDROID_JAR" com.aruno.foolquest.widget.next.BackupFormatTest
  "$WIDGET_JAVAC" --release 8 -encoding UTF-8 -classpath "build/classes:build/deps/json.jar:$ANDROID_JAR" -d build/test tests/CanonicalStateTest.java
  java -cp "build/test:build/classes:build/deps/json.jar:$ANDROID_JAR" com.aruno.foolquest.widget.next.CanonicalStateTest
  python3 scripts/test-backup-failure.py build/deps/json.jar
  python3 scripts/test-widget-render-order.py
  python3 scripts/test-revenue-ownership.py build/deps/json.jar
  python3 scripts/test-update-failure.py build/deps/json.jar
fi

