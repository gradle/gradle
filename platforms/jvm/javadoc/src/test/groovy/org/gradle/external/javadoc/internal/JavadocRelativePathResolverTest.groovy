/*
 * Copyright 2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.gradle.external.javadoc.internal

import spock.lang.Specification

class JavadocRelativePathResolverTest extends Specification {

    static final File BASE = new File("base").absoluteFile
    static final String SEP = File.pathSeparator

    def resolver = new JavadocRelativePathResolver(BASE)

    def "resolves value #value of option #option"() {
        expect:
        resolver.resolveOptionValue(option, value) == expected

        where:
        option                | value                            | expected
        "overview"            | "src/overview.html"              | abs("src/overview.html")
        "-add-stylesheet"     | "extra.css"                      | abs("extra.css")
        "-legal-notices"      | "none"                           | "none"
        "-legal-notices"      | "default"                        | "default"
        "-legal-notices"      | "legal"                          | abs("legal")
        "-system"             | "none"                           | "none"
        "sourcepath"          | "a${SEP}b"                       | "${abs("a")}${SEP}${abs("b")}"
        "-module-path"        | "libs"                           | abs("libs")
        "-snippet-path"       | "snippets"                       | abs("snippets")
        "-patch-module"       | "my.mod=src/patch"               | "my.mod=${abs("src/patch")}"
        "-module-source-path" | "my.mod=src/main/java"           | "my.mod=${abs("src/main/java")}"
        "-module-source-path" | "src/*/java"                     | abs("src/*/java")
        "overview"            | BASE.absolutePath                | BASE.absolutePath
        "overview"            | "https://example.com/o.html"     | "https://example.com/o.html"
        "overview"            | ""                               | ""
        "bottom"              | "relative/looking"               | "relative/looking"
        "windowtitle"         | "src/title"                      | "src/title"
        "Xdoclint:none"       | "-quiet"                         | "-quiet"
    }

    def "resolves single files and keeps URLs"() {
        expect:
        resolver.resolveFile("package-lists/jdk") == abs("package-lists/jdk")
        resolver.resolveFile("https://docs.oracle.com/javase/8/docs/api/") == "https://docs.oracle.com/javase/8/docs/api/"
        resolver.resolveFile("file:/tmp/list") == "file:/tmp/list"
    }

    private static String abs(String path) {
        return new File(BASE, path).absolutePath
    }
}
