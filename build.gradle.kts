plugins {
    id("com.android.application") version "9.5.3" apply false
    // AGP 9 compiles Kotlin itself (built-in Kotlin); KSP is for the AppFunctions compiler
    id("com.google.devtools.ksp") version "2.3.15" apply false
}
