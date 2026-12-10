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
package org.gradle.plugins.ide.api;

import org.gradle.internal.xml.XmlTransformer;

/**
 * Models the merging capabilities of XML-based configuration.
 * <p>
 * For examples see docs for {@link org.gradle.plugins.ide.eclipse.model.EclipseProject}
 * or {@link org.gradle.plugins.ide.idea.model.IdeaProject} and others.
 * @since 1.0
 */
public class XmlFileContentMerger extends FileContentMerger {

    /**
     * Creates a new {@code XmlFileContentMerger}.
     *
     * @since 1.0
     */
    public XmlFileContentMerger(XmlTransformer xmlTransformer) {
    }
}
