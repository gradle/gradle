/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.api.internal.provider.views


import org.gradle.api.provider.MapProperty
import org.gradle.util.TestUtil
import spock.lang.Specification

class MapPropertyMapViewTest extends Specification {
    MapProperty<String, String> mapProperty

    def setup() {
        mapProperty = TestUtil.propertyFactory().mapProperty(String, String)
    }

    def "#method keeps the convention of the backed property (#state)"() {
        given:
        initialize(mapProperty)
        Map<String, String> map = new MapPropertyMapView<>(mapProperty)

        when:
        put(map)

        then:
        mapProperty.get() == expected

        where:
        method   | state            | initialize                                         | put                        | expected
        "put"    | "no value"       | { MapProperty p -> }                               | { it.put("b", "2") }       | [b: "2"]
        "put"    | "convention"     | { MapProperty p -> p.convention([a: "1"]) }        | { it.put("b", "2") }       | [a: "1", b: "2"]
        "put"    | "explicit value" | { MapProperty p -> p.set([a: "1"]) }               | { it.put("b", "2") }       | [a: "1", b: "2"]
        "putAll" | "no value"       | { MapProperty p -> }                               | { it.putAll([b: "2"]) }    | [b: "2"]
        "putAll" | "convention"     | { MapProperty p -> p.convention([a: "1"]) }        | { it.putAll([b: "2"]) }    | [a: "1", b: "2"]
        "putAll" | "explicit value" | { MapProperty p -> p.set([a: "1"]) }               | { it.putAll([b: "2"]) }    | [a: "1", b: "2"]
    }

    def "setting a view on its own property keeps the value"() {
        given:
        mapProperty.convention([a: "1"])
        Map<String, String> map = new MapPropertyMapView<>(mapProperty)

        when:
        map.put("b", "2")
        mapProperty.set(map)

        then:
        mapProperty.get() == [a: "1", b: "2"]
    }

    def "map modification operations should be visible on backed provider"() {
        given:
        mapProperty.put("first", "value1")
        Map<String, String> map = new MapPropertyMapView<>(mapProperty)

        when:
        map.put("second", "value2")
        map.put("third", "value3")
        map.putAll(["forth": "value4", "fifth": "value5"])

        then:
        mapProperty.get() == ["first": "value1", "second": "value2", "third": "value3", "forth": "value4", "fifth": "value5"]

        when:
        map.remove("third")

        then:
        mapProperty.get() == ["first": "value1", "second": "value2", "forth": "value4", "fifth": "value5"]
        map.size() == 4

        when:
        map.put("third", "value3")

        then:
        mapProperty.get() == ["first": "value1", "second": "value2", "third": "value3", "forth": "value4", "fifth": "value5"]
        map.size() == 5

        when:
        map.replace("third", "value33")
        map.replace("second", "value22")

        then:
        mapProperty.get() == ["first": "value1", "second": "value22", "third": "value33", "forth": "value4", "fifth": "value5"]

        when:
        def entrySet = map.entrySet()
        def removedForth = entrySet.remove(new AbstractMap.SimpleEntry<>("forth", "value4"))
        def removedFifthEmptyValue = entrySet.remove(new AbstractMap.SimpleEntry<>("fifth", ""))
        def removedFifthNullValue = entrySet.remove(new AbstractMap.SimpleEntry<>("fifth", null))
        def removedNull = entrySet.remove(new AbstractMap.SimpleEntry<>(null, null))

        then:
        mapProperty.get() == ["first": "value1", "second": "value22", "third": "value33", "fifth": "value5"]
        removedForth
        !removedFifthEmptyValue
        !removedFifthNullValue
        !removedNull
    }

    def "map modification operations works with Groovy methods"() {
        given:
        Map<String, String> map = new MapPropertyMapView<>(mapProperty)

        when:
        map.putAll(["first": "value1", "second": "value2", "third": "value3", "forth": "value4", "fifth": "value5"])

        then:
        mapProperty.get() == ["first": "value1", "second": "value2", "third": "value3", "forth": "value4", "fifth": "value5"]

        when:
        map.removeAll { it.key in ["first", "third", "forth"] }

        then:
        mapProperty.get() == ["second": "value2", "fifth": "value5"]

        when:
        map.putAll(["first": "value1", "second": "value2", "third": "value3", "forth": "value4", "fifth": "value5"])
        map.retainAll { it.key in ["first", "third", "forth"] }

        then:
        mapProperty.get() == ["first": "value1", "third": "value3", "forth": "value4"]
    }

    def "contains operations work"() {
        given:
        mapProperty.put("first", "value1")
        Map<String, String> map = new MapPropertyMapView<>(mapProperty)

        when:
        map.put("second", "value2")
        map.put("third", "value3")

        then:
        map.containsKey("first")
        map.containsKey("second")
        map.containsKey("third")
        map.containsValue("value1")
        map.containsValue("value2")
        map.containsValue("value3")

        when:
        map.remove("third")

        then:
        map.containsKey("first")
        map.containsKey("second")
        !map.containsKey("third")
        !map.containsValue("value3")
    }

    def "provider modifications should be visible on the map"() {
        given:
        mapProperty.put("first", "value1")
        Map<String, String> map = new MapPropertyMapView<>(mapProperty)

        when:
        mapProperty.put("second", "value2")
        mapProperty.put("third", "value3")

        then:
        map == ["first": "value1", "second": "value2", "third": "value3"]

        when:
        mapProperty.putAll(["forth": "value4", "fifth": "value5"])

        then:
        map == ["first": "value1", "second": "value2", "third": "value3", "forth": "value4", "fifth": "value5"]
        map.containsKey("first")
        map.containsKey("second")
        map.containsKey("third")
        map.containsKey("forth")
        map.containsKey("forth")
    }
}
