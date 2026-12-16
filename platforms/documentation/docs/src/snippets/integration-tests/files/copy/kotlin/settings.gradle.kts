// tag::change-default-exclusions[]
fileSystem {
    includedPatterns.addAll("**/.git", "**/.git/**")
}
// end::change-default-exclusions[]
rootProject.name = "copy"
