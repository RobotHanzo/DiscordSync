// Root build: shared coordinates only. Each module configures itself.
allprojects {
    group = "dev.robothanzo.discordsync"
    // `version` comes from gradle.properties; CI overrides it with -Pversion=<tag> on release.
}
