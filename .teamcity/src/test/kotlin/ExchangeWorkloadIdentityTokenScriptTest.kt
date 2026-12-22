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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Runs the script against a stub `curl` that records its arguments and config, and answers with canned responses. */
class ExchangeWorkloadIdentityTokenScriptTest {
    @TempDir
    lateinit var dir: File

    private val otherKeysBefore = "gbt-td.grdev.net=td-key"
    private val otherKeysAfter = "eun-edge.gradle.org=eun-key;ge.gradle.org=ge=key==;develocity.gradle.org=dv-key"
    private val keyMap = "$otherKeysBefore;usw2-edge.gradle.org=usw2-key;$otherKeysAfter"
    private val oidcToken = "header.claims.signature"

    @Test
    fun `stands down unless the kill switch is true`() {
        listOf("false", "", "TRUE").forEach {
            assertStandsDown(run("WORKLOAD_IDENTITY_ENABLED" to it), "workload-identity-disabled")
        }
    }

    @Test
    fun `stands down for personal builds`() {
        assertStandsDown(run("BUILD_IS_PERSONAL" to "true"), "workload-identity-personal")
    }

    @Test
    fun `replaces only the key of the host`() {
        val result = run()

        assertEquals(0, result.exitCode, result.output)
        assertEquals("$otherKeysBefore;usw2-edge.gradle.org=access-token;$otherKeysAfter", result.newKeyMap)
        assertTrue(result.output.contains("##teamcity[addBuildTag 'workload-identity-exchanged']"))
        assertNoSecrets(result)

        val (mint, exchange) = result.requests
        assertTrue(mint.contains("--get --data-urlencode aud=develocity.gradle.org https://tc.example.com/app/oidc-jwt/issue"), mint)
        assertTrue(mint.endsWith("user = \"build-user:build-password\""), mint)
        assertTrue(exchange.contains("-X POST https://usw2-edge.gradle.org/api/auth/token?expiresInHours=2"), exchange)
        assertTrue(exchange.endsWith("header = \"Authorization: Bearer $oidcToken\""), exchange)
    }

    @Test
    fun `adds the host when it has no key`() {
        assertEquals("$otherKeysAfter;usw2-edge.gradle.org=access-token", run("DEVELOCITY_ACCESS_KEY" to otherKeysAfter).newKeyMap)
        assertEquals("usw2-edge.gradle.org=access-token", run("DEVELOCITY_ACCESS_KEY" to "").newKeyMap)
    }

    @Test
    fun `fails when minting fails`() {
        assertFails(run("MINT_STATUS" to "403"), "Minting the OIDC token failed with HTTP status 403")
        assertFails(run("MINT_BODY" to "<html>log in</html>"), "Minting the OIDC token returned HTTP status 200 but no token")
        assertFails(run("CURL_EXIT" to "7", "MINT_STATUS" to "000"), "Minting the OIDC token failed with HTTP status 000, curl exit code 7")
    }

    @Test
    fun `fails when exchanging fails`() {
        assertFails(run("EXCHANGE_STATUS" to "401"), "Exchanging the OIDC token at usw2-edge.gradle.org failed with HTTP status 401")
    }

    @Test
    fun `escapes the key map`() {
        val result = run("EXCHANGE_BODY" to "a|b'c[d]e", "DEVELOCITY_ACCESS_KEY" to "ge.gradle.org=x\ny'|[]")

        assertEquals("ge.gradle.org=x|ny|'|||[|];usw2-edge.gradle.org=a||b|'c|[d|]e", result.newKeyMap)
    }

    private fun assertStandsDown(
        result: Result,
        tag: String,
    ) {
        assertEquals(0, result.exitCode, result.output)
        assertTrue(result.output.contains("##teamcity[addBuildTag '$tag']"), result.output)
        assertEquals(null, result.newKeyMap)
        assertEquals(emptyList<String>(), result.requests)
        assertNoSecrets(result)
    }

    private fun assertFails(
        result: Result,
        problem: String,
    ) {
        assertEquals(1, result.exitCode, result.output)
        assertTrue(result.output.contains("##teamcity[buildProblem description='Workload Identity: $problem']"), result.output)
        assertEquals(null, result.newKeyMap)
        assertNoSecrets(result)
    }

    private fun assertNoSecrets(result: Result) {
        val visible =
            result.output
                .lines()
                .filterNot { it.startsWith("##teamcity[setParameter ") }
                .joinToString("\n")
        listOf("td-key", "usw2-key", "dv-key", "access-token", oidcToken, "build-password", "<html>").forEach {
            assertFalse(visible.contains(it), visible)
        }
    }

    private class Result(
        val exitCode: Int,
        val output: String,
        val requests: List<String>,
    ) {
        val newKeyMap =
            Regex("^##teamcity\\[setParameter name='env.DEVELOCITY_ACCESS_KEY' value='(.*)']$", RegexOption.MULTILINE)
                .find(output)
                ?.groupValues
                ?.get(1)
    }

    private fun run(vararg overrides: Pair<String, String>): Result {
        val requests = File(dir, "requests").apply { writeText("") }
        File(dir, "curl").apply {
            writeText(
                """
                #!/bin/bash
                { echo "${'$'}*"; cat; echo ---; } >> "${'$'}REQUESTS"
                while [ "${'$'}1" != "-o" ]; do shift; done
                case "${'$'}*" in
                  */app/oidc-jwt/issue*) printf '%s' "${'$'}MINT_BODY" > "${'$'}2"; printf '%s' "${'$'}MINT_STATUS" ;;
                  *) printf '%s' "${'$'}EXCHANGE_BODY" > "${'$'}2"; printf '%s' "${'$'}EXCHANGE_STATUS" ;;
                esac
                exit "${'$'}CURL_EXIT"
                """.trimIndent(),
            )
            setExecutable(true)
        }
        val process =
            ProcessBuilder("bash", "scripts/exchange-workload-identity-token.sh")
                .redirectErrorStream(true)
                .apply {
                    environment().remove("BUILD_IS_PERSONAL")
                    environment() +=
                        mapOf(
                            "PATH" to "$dir:${System.getenv("PATH")}",
                            "REQUESTS" to requests.path,
                            "WORKLOAD_IDENTITY_ENABLED" to "true",
                            "WORKLOAD_IDENTITY_HOST" to "usw2-edge.gradle.org",
                            "WORKLOAD_IDENTITY_AUDIENCE" to "develocity.gradle.org",
                            "WORKLOAD_IDENTITY_EXPIRES_IN_HOURS" to "2",
                            "TEAMCITY_SERVER_URL" to "https://tc.example.com",
                            "TEAMCITY_BUILD_CREDENTIALS" to "build-user:build-password",
                            "DEVELOCITY_ACCESS_KEY" to keyMap,
                            "MINT_STATUS" to "200",
                            "MINT_BODY" to oidcToken,
                            "EXCHANGE_STATUS" to "200",
                            "EXCHANGE_BODY" to "access-token",
                            "CURL_EXIT" to "0",
                        ) + overrides
                }.start()
        val output = process.inputStream.bufferedReader().readText()
        return Result(process.waitFor(), output, requests.readText().split("\n---\n").filter { it.isNotBlank() })
    }
}
