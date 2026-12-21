/*
 * Copyright 2011 the original author or authors.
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

package org.gradle.plugins.ide.idea

import org.gradle.plugins.ide.AbstractIdeIntegrationTest
import org.junit.jupiter.api.Test

class IdeaWorkspaceIntegrationTest extends AbstractIdeIntegrationTest {

    @Test
    void enablesCustomizationOfIws() {
        //when
        expectTaskDeprecations("ideaModule", "ideaProject", "ideaWorkspace", "idea")
        expectTaskTypeDeprecations(
                ("org.gradle.plugins.ide.idea.model.IdeaWorkspace"): 2,
                ("org.gradle.plugins.ide.api.XmlFileContentMerger.withXml"): 2,
        )
        runIdeaTask '''
            apply plugin: "java"
            apply plugin: "idea"

            idea.workspace.iws.withXml { it.asNode().appendNode('foo', 'bar') }

            idea {
                workspace {
                    iws {
                        withXml {
                            it.asNode().appendNode('stay', 'happy')
                        }
                    }
                }
            }
        '''

        //then
        String content = getFile([:], "root.iws").text
        assert content.contains("<foo>bar")
        assert content.contains("<stay>happy")
    }
}
