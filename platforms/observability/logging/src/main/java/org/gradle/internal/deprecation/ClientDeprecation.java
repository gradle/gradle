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

package org.gradle.internal.deprecation;

import com.google.common.base.Objects;
import org.gradle.api.problems.DocLink;
import org.gradle.api.problems.internal.DocLinkInternal;
import org.jspecify.annotations.Nullable;

import java.io.Serializable;

/**
 * A deprecation that the Gradle client reported to its {@link ClientDeprecationLogger}, for the build to emit.
 * <p>
 * It holds only strings, so it can be sent to the daemon. The build emits it with {@link DeprecationLogger#nagUserWith(ClientDeprecation)}.
 */
public final class ClientDeprecation implements Serializable {

    private final String summary;
    private final String removalDetails;
    @Nullable
    private final String advice;
    @Nullable
    private final String context;
    @Nullable
    private final String documentationUrl;
    @Nullable
    private final String consultDocumentationMessage;
    private final String problemName;

    public ClientDeprecation(
        String summary,
        String removalDetails,
        @Nullable String advice,
        @Nullable String context,
        @Nullable String documentationUrl,
        @Nullable String consultDocumentationMessage,
        String problemName
    ) {
        if ((documentationUrl == null) != (consultDocumentationMessage == null)) {
            throw new IllegalArgumentException("The documentation URL and the message to consult it must both be set, or both be null.");
        }
        this.summary = summary;
        this.removalDetails = removalDetails;
        this.advice = advice;
        this.context = context;
        this.documentationUrl = documentationUrl;
        this.consultDocumentationMessage = consultDocumentationMessage;
        this.problemName = problemName;
    }

    static ClientDeprecation of(DeprecationMessage message) {
        DocLink documentation = message.getDocumentation();
        String documentationUrl = null;
        String consultDocumentationMessage = null;
        if (documentation != null) {
            documentationUrl = documentation.getUrl();
            consultDocumentationMessage = ((DocLinkInternal) documentation).getConsultDocumentationMessage();
        }
        return new ClientDeprecation(
            message.getSummary(),
            message.getRemovalDetails(),
            message.getAdvice(),
            message.getContext(),
            documentationUrl,
            consultDocumentationMessage,
            message.getProblemName()
        );
    }

    /**
     * The client runs no user code, so a client deprecation is always about how Gradle was invoked.
     */
    DeprecationMessage toDeprecationMessage() {
        Documentation documentation = documentationUrl == null || consultDocumentationMessage == null
            ? null
            : Documentation.resolved(documentationUrl, consultDocumentationMessage);
        return new DeprecationMessage(summary, removalDetails, advice, context, documentation, DeprecatedFeatureUsage.Type.BUILD_INVOCATION, problemName);
    }

    public String getSummary() {
        return summary;
    }

    public String getRemovalDetails() {
        return removalDetails;
    }

    @Nullable
    public String getAdvice() {
        return advice;
    }

    @Nullable
    public String getContext() {
        return context;
    }

    @Nullable
    public String getDocumentationUrl() {
        return documentationUrl;
    }

    @Nullable
    public String getConsultDocumentationMessage() {
        return consultDocumentationMessage;
    }

    public String getProblemName() {
        return problemName;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ClientDeprecation)) {
            return false;
        }
        ClientDeprecation that = (ClientDeprecation) o;
        return summary.equals(that.summary)
            && removalDetails.equals(that.removalDetails)
            && Objects.equal(advice, that.advice)
            && Objects.equal(context, that.context)
            && Objects.equal(documentationUrl, that.documentationUrl)
            && Objects.equal(consultDocumentationMessage, that.consultDocumentationMessage)
            && problemName.equals(that.problemName);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(summary, removalDetails, advice, context, documentationUrl, consultDocumentationMessage, problemName);
    }

    @Override
    public String toString() {
        return toDeprecationMessage().toDeprecatedFeatureUsage(ClientDeprecation.class).formattedMessage();
    }
}
