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

package org.gradle.launcher.cli

import groovy.json.JsonSlurper
import spock.lang.Specification

class SimpleJsonWriterTest extends Specification {

    def "writes #description on a single line"() {
        expect:
        SimpleJsonWriter.compact(json(value)) == expected

        where:
        description     | value                                    | expected
        "an empty object"  | [:]                                      | '{}'
        "strings"          | [a: "b", c: "d"]                         | '{"a":"b","c":"d"}'
        "numbers"          | [small: 1, large: 12345678901L]          | '{"small":1,"large":12345678901}'
        "booleans"         | [yes: true, no: false]                   | '{"yes":true,"no":false}'
        "nested objects"   | [outer: [inner: 1], empty: [:]]          | '{"outer":{"inner":1},"empty":{}}'
        "lists"            | [list: [1, "two", [three: 3]], none: []] | '{"list":[1,"two",{"three":3}],"none":[]}'
    }

    def "writes nested values over multiple lines"() {
        expect:
        SimpleJsonWriter.pretty(json([a: "b", map: [c: 1], list: [true, [:]], empty: []])) == '''\
            {
              "a": "b",
              "map": {
                "c": 1
              },
              "list": [
                true,
                {}
              ],
              "empty": []
            }'''.stripIndent()
    }

    def "escapes #description"() {
        expect:
        SimpleJsonWriter.compact(json([value: value])) == "{\"value\":\"$expected\"}"
        new JsonSlurper().parseText(SimpleJsonWriter.compact(json([value: value]))).value == value

        where:
        description          | value             | expected
        "quotes"             | 'say "hi"'        | 'say \\"hi\\"'
        "backslashes"        | 'C:\\dir'         | 'C:\\\\dir'
        "line breaks"        | "a\nb\r\nc"       | 'a\\nb\\r\\nc'
        "tabs"               | "a\tb"            | 'a\\tb'
        "control characters" | "a\u0001b\u001fc" | 'a\\u0001b\\u001fc'
        "non-ASCII text"     | "héllo ✓"         | 'héllo ✓'
    }

    def "rejects values it cannot write"() {
        when:
        SimpleJsonWriter.compact(new JsonObject().put("value", new Object()))

        then:
        thrown(IllegalArgumentException)
    }

    def "writes the fields in the order they were first put"() {
        expect:
        SimpleJsonWriter.compact(new JsonObject().put("b", 1).put("a", 2).put("b", 3)) == '{"b":3,"a":2}'
    }

    def "writes a copy without the fields put after it was made"() {
        given:
        def original = new JsonObject().put("a", 1)
        def copy = original.copy().put("b", 2)

        expect:
        SimpleJsonWriter.compact(original) == '{"a":1}'
        SimpleJsonWriter.compact(copy) == '{"a":1,"b":2}'
    }

    def "rejects maps"() {
        when:
        SimpleJsonWriter.compact(new JsonObject().put("value", [a: 1]))

        then:
        thrown(IllegalArgumentException)
    }

    private static Object json(Object value) {
        if (value instanceof Map) {
            def object = new JsonObject()
            value.each { name, field -> object.put(name as String, json(field)) }
            return object
        }
        if (value instanceof List) {
            return value.collect { json(it) }
        }
        return value
    }
}
