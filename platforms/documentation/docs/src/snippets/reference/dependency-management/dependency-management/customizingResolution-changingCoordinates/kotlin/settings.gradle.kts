rootProject.name = "changing-coordinates"

dependencyResolutionManagement {
    repositories {
        maven { url = uri(layout.settingsDirectory.dir("repo")) }
    }
}

include("substitution")
include("each-dependency")
