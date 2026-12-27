plugins {
    `java-library`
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

// tag::test-retry[]
tasks.test {
    retry {
        maxRetries = 2
    }
}
// end::test-retry[]

// tag::test-retry-max-failures[]
tasks.test {
    retry {
        maxFailures = 20
    }
}
// end::test-retry-max-failures[]

// tag::test-retry-filter[]
tasks.test {
    retry {
        filter {
            // Only retry the tests of classes with a matching name and a matching annotation
            includeClasses.add("*IntegrationTest")
            includeAnnotationClasses.add("com.example.Flaky")

            // Never retry the tests of classes with a matching name or a matching annotation
            excludeClasses.add("*DatabaseMigrationTest")
            excludeAnnotationClasses.add("com.example.NonRetryable")
        }
    }
}
// end::test-retry-filter[]

// tag::test-retry-class[]
tasks.test {
    retry {
        classRetry {
            includeClasses.add("*StatefulIntegrationTest")
            includeAnnotationClasses.add("com.example.RetryAsClass")
        }
    }
}
// end::test-retry-class[]
