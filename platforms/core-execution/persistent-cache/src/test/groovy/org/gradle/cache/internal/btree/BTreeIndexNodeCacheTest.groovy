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

package org.gradle.cache.internal.btree

import spock.lang.Specification

class BTreeIndexNodeCacheTest extends Specification {

    def "trim evicts the least recently used clean nodes"() {
        given:
        def a = node(100)
        def b = node(200)
        def c = node(300)
        def cache = new BTreeIndexNodeCache(2 * a.bytes.length + 2 * 96)
        cache.put(a)
        cache.put(b)
        cache.put(c)
        cache.get(100)

        when:
        cache.trim()

        then:
        cache.get(100).is(a)
        cache.get(200) == null
        cache.get(300).is(c)
    }

    def "trim keeps dirty nodes"() {
        given:
        def dirty = node(100)
        dirty.markDirty()
        def clean = node(200)
        def cache = new BTreeIndexNodeCache(0)
        cache.put(dirty)
        cache.put(clean)

        when:
        cache.trim()

        then:
        cache.get(100).is(dirty)
        cache.get(200) == null
        cache.bytes() == dirty.bytes.length + 96

        when:
        dirty.markClean()
        cache.trim()

        then:
        cache.get(100) == null
        cache.bytes() == 0
    }

    private static BTreeIndexNode node(long pos) {
        def node = BTreeIndexNode.empty(4)
        node.pos = pos
        return node
    }
}
