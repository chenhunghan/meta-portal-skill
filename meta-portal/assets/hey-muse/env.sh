# Finds the Android SDK and JDK 17, for the other scripts. Set ANDROID_HOME and JAVA_HOME if these guesses miss.
for D in "${ANDROID_HOME:-}" /opt/homebrew/share/android-commandlinetools /usr/local/share/android-commandlinetools ~/Library/Android/sdk ~/Android/Sdk; do
  [ -n "$D" ] && [ -d "$D/platforms" ] && SDK=$D && break
done
[ -n "${SDK:-}" ] || { echo "No Android SDK found. Set ANDROID_HOME."; exit 1; }
if [ -z "${JAVA_HOME:-}" ] && command -v brew >/dev/null; then JAVA_HOME=$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home; fi
[ -x "${JAVA_HOME:-}/bin/javac" ] || JAVA_HOME=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
export JAVA_HOME ANDROID_HOME=$SDK
