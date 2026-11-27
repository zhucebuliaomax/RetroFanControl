# Build and test

Use the project Gradle wrapper for builds and tests. Keep its single-use JVM
and in-process Kotlin compiler settings enabled. Tests and assembly for the
same change can share one invocation.

After each build or test run, including a failure or cancellation, verify that
its Gradle JVM, Kotlin compiler and test workers have exited. If a process
lingers, confirm its PID belongs to the finished run and stop it gracefully.
Leave other builds, IDEs and the device's running app alone.
