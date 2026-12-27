// tag::use-plugin[]
plugins {
    groovy
}
// end::use-plugin[]

repositories {
    mavenCentral()
}

// tag::groovy-test-dependency[]
dependencies {
    testImplementation("org.codehaus.groovy:groovy-all:2.4.15")
}
// end::groovy-test-dependency[]

// tag::groovy-dependency[]
dependencies {
    implementation("org.codehaus.groovy:groovy-all:2.4.15")
}
// end::groovy-dependency[]

// tag::bundled-groovy-dependency[]
dependencies {
    implementation(localGroovy())
}
// end::bundled-groovy-dependency[]

dependencies {
    testImplementation("junit:junit:4.13.2")
}
