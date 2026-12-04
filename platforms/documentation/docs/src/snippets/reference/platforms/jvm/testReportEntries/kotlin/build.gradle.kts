import com.example.OwnerContributor

plugins {
    java
}

repositories {
    mavenCentral()
}

testing {
    suites {
        named<JvmTestSuite>("test") {
            useJUnitJupiter()
        }
    }
}

// tag::test-report-entries[]
tasks.test {
    reports {
        customHtmlReportEntries.register("owner", OwnerContributor::class.java) {
            team = "Team Testing"
        }
    }
}

tasks.register<TestReport>("testReport") {
    destinationDirectory = reporting.baseDirectory.dir("allTests")
    testResults.from(tasks.test.flatMap { it.binaryResultsDirectory })
    customHtmlReportEntries.register("owner", OwnerContributor::class.java) {
        team = "Team Testing"
    }
}
// end::test-report-entries[]
