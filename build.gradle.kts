tasks.register("assembleInputRuntime") {
    group = "build"
    description = "Builds the unsigned SWingRDP Input Runtime release APK."
    dependsOn(gradle.includedBuild("input-runtime").task(":app:assembleRelease"))
}
