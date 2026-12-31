// tag::change-default-exclusions[]
fileSystem {
    disabledDefaultExcludePatterns.addAll("**/.git", "**/.git/**")
}
// end::change-default-exclusions[]
rootProject.name = "copy"
