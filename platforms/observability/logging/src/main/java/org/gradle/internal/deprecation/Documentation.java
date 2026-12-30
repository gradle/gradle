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

package org.gradle.internal.deprecation;

import com.google.common.base.Objects;
import com.google.common.base.Preconditions;
import org.gradle.api.internal.DocumentationRegistry;
import org.gradle.api.problems.DocLink;
import org.gradle.api.problems.internal.DocLinkInternal;
import org.jspecify.annotations.Nullable;

import javax.annotation.CheckReturnValue;

public abstract class Documentation implements DocLinkInternal {
    public static final String RECOMMENDATION = "For more %s, please refer to %s in the Gradle documentation.";
    private static final DocumentationRegistry DOCUMENTATION_REGISTRY = new DocumentationRegistry();

    public static Documentation userManual(String id, String section) {
        return new UserGuide(id, section);
    }

    public static Documentation userManual(String id) {
        return new UserGuide(id, null);
    }

    public static Documentation upgradeMinorGuide(int majorVersion, String upgradeGuideSection) {
        return UpgradeGuide.forMinorVersion(majorVersion, upgradeGuideSection);
    }

    public static Documentation upgradeMajorGuide(int majorVersion, String upgradeGuideSection) {
        return UpgradeGuide.forMajorVersion(majorVersion, upgradeGuideSection);
    }

    public static Documentation dslReference(Class<?> targetClass, String property) {
        return new DslReference(targetClass, property);
    }

    public static Documentation kotlinDslExtensionReference(String extensionName) {
        return new KotlinDslExtensionReference(extensionName);
    }

    /**
     * A reference whose URL and message are already resolved, for example by another process.
     */
    static Documentation resolved(String url, String consultDocumentationMessage) {
        return new Resolved(url, consultDocumentationMessage);
    }

    @Override
    public String getConsultDocumentationMessage() {
        return String.format(RECOMMENDATION, "information", getUrl());
    }

    private static abstract class SerializableDocumentation extends Documentation {
    }

    private static class Resolved extends SerializableDocumentation {
        private final String url;
        private final String consultDocumentationMessage;

        private Resolved(String url, String consultDocumentationMessage) {
            this.url = Preconditions.checkNotNull(url);
            this.consultDocumentationMessage = Preconditions.checkNotNull(consultDocumentationMessage);
        }

        @Override
        public String getUrl() {
            return url;
        }

        @Override
        public String getConsultDocumentationMessage() {
            return consultDocumentationMessage;
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (!(o instanceof Resolved)) {
                return false;
            }
            Resolved that = (Resolved) o;
            return url.equals(that.url) && consultDocumentationMessage.equals(that.consultDocumentationMessage);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(url, consultDocumentationMessage);
        }
    }

    public static abstract class AbstractBuilder<T> {
        public abstract T withDocumentation(@Nullable DocLink documentation);

        /**
         * Allows proceeding without including any documentation reference.
         * Consider using one of the documentation providing methods instead.
         */
        @CheckReturnValue
        public T undocumented() {
            return withDocumentation(null);
        }

        /**
         * Output: See USER_MANUAL_URL for more details.
         */
        @CheckReturnValue
        public T withUserManual(String documentationId, String section) {
            return withDocumentation(Documentation.userManual(documentationId, section));
        }

        /**
         * Output: See DSL_REFERENCE_URL for more details.
         */
        @CheckReturnValue
        public T withDslReference(Class<?> targetClass, String property) {
            return withDocumentation(Documentation.dslReference(targetClass, property));
        }

        /**
         * Output: Consult the upgrading guide for further information: UPGRADE_GUIDE_URL
         */
        @CheckReturnValue
        public T withUpgradeGuideSection(int majorVersion, String upgradeGuideSection) {
            return withDocumentation(Documentation.upgradeMinorGuide(majorVersion, upgradeGuideSection));
        }
    }

    private static class UserGuide extends SerializableDocumentation {
        private final String page;
        private final String section;

        private final String topic;

        private UserGuide(String id, @Nullable String section) {
            this.page = Preconditions.checkNotNull(id);
            this.section = section;
            this.topic = null;
        }

        @Override
        public String getUrl() {
            if (section == null) {
                return DOCUMENTATION_REGISTRY.getDocumentationFor(page);
            }
            if (topic == null) {
                return DOCUMENTATION_REGISTRY.getDocumentationFor(page, section);
            }
            return DOCUMENTATION_REGISTRY.getDocumentationRecommendationFor(topic, page, section);
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (!(o instanceof UserGuide)) {
                return false;
            }
            UserGuide userGuide = (UserGuide) o;
            return Objects.equal(page, userGuide.page) && Objects.equal(section, userGuide.section) && Objects.equal(topic, userGuide.topic);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(page, section, topic);
        }
    }

    private static class UpgradeGuide extends UserGuide {

        private UpgradeGuide(String basePath, String section) {
            super(basePath, section);
        }

        public static UpgradeGuide forMinorVersion(int majorVersion, String section) {
            return new UpgradeGuide("upgrading_version_" + majorVersion, section);
        }

        public static UpgradeGuide forMajorVersion(int majorVersion, String section) {
            return new UpgradeGuide("upgrading_major_version_" + majorVersion, section);
        }

        @Override
        public String getConsultDocumentationMessage() {
            return "Consult the upgrading guide for further information: " + getUrl();
        }
    }

    private static class DslReference extends SerializableDocumentation {
        private final Class<?> targetClass;
        private final String property;

        public DslReference(Class<?> targetClass, String property) {
            this.targetClass = Preconditions.checkNotNull(targetClass);
            this.property = Preconditions.checkNotNull(property);
        }

        @Override
        public String getUrl() {
            return DOCUMENTATION_REGISTRY.getDslRefForProperty(targetClass, property);
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (!(o instanceof DslReference)) {
                return false;
            }
            DslReference that = (DslReference) o;
            return Objects.equal(targetClass, that.targetClass) && Objects.equal(property, that.property);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(targetClass, property);
        }
    }

    private static class KotlinDslExtensionReference extends SerializableDocumentation {
        private final String extensionName;

        public KotlinDslExtensionReference(String extensionName) {
            this.extensionName = extensionName;
        }

        @Override
        public String getUrl() {
            return DOCUMENTATION_REGISTRY.getKotlinDslRefForExtension(extensionName);
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (!(o instanceof KotlinDslExtensionReference)) {
                return false;
            }
            KotlinDslExtensionReference that = (KotlinDslExtensionReference) o;
            return Objects.equal(extensionName, that.extensionName);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(extensionName);
        }
    }

}



