# Source from the project root to use the optional local toolchain.
if [ -x "$PWD/.local/jdk/bin/java" ]; then
    export JAVA_HOME="$PWD/.local/jdk"
    export PATH="$JAVA_HOME/bin:$PATH"
fi
if [ -d "$PWD/.local/sdk/platforms/android-35" ]; then
    export ANDROID_HOME="$PWD/.local/sdk"
    export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
fi
