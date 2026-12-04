// tag::avoid-this[]
plugins {
    application // <2>
}

dependencies {
    implementation("com.google.guava:guava:33.8.0-jre") // <3>
    implementation("commons-lang:commons-lang:2.6")
}

application {
    mainClass = "org.example.Main"
}
// end::avoid-this[]
