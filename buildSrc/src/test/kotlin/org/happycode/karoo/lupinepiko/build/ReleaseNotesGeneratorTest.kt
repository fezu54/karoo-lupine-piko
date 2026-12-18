package org.happycode.karoo.lupinepiko.build

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

class ReleaseNotesGeneratorTest : ShouldSpec({

    should("classify feat fix refactor and breaking commits as release triggering") {
        // given
        val releaseCommits = listOf(
            ReleaseCommit(subject = "feat: add quick dim toggle"),
            ReleaseCommit(subject = "feat(autodim): dim light automatically when stopped (#24)"),
            ReleaseCommit(subject = "fix(ble): stabilize reconnect after standby (#35)"),
            ReleaseCommit(subject = "refactor(domain)!: simplify light mode state machine"),
            ReleaseCommit(subject = "chore: [BREAKING] drop legacy classic packet parser"),
            ReleaseCommit(
                subject = "chore: update public api",
                body = "Some explanation\n\nBREAKING CHANGE: removed legacy stream"
            ),
            ReleaseCommit(
                subject = "chore: update public api",
                body = "BREAKING-CHANGE: renamed preference key"
            )
        )

        // when / then
        releaseCommits.forEach { commit ->
            ReleaseCommitClassifier.isReleaseTriggering(commit).shouldBeTrue()
        }
    }

    should("classify non release conventional commit types as non release triggering") {
        // given
        val nonReleaseCommits = listOf(
            ReleaseCommit(
                subject = "build(deps): bump io.mockk:mockk from 1.14.12 to 1.14.13 (#38)",
                body = "Bumps mockk from 1.14.12 to 1.14.13.\n\nSigned-off-by: dependabot[bot]"
            ),
            ReleaseCommit(subject = "ci: cache gradle dependencies"),
            ReleaseCommit(subject = "chore(agent): update guidelines (#36)"),
            ReleaseCommit(subject = "docs: document Karoo extension setup"),
            ReleaseCommit(subject = "perf: reduce BLE notification allocations"),
            ReleaseCommit(subject = "style: format gradle build scripts"),
            ReleaseCommit(subject = "test: add parser edge case coverage"),
            ReleaseCommit(subject = "revert: undo temporary logging")
        )

        // when / then
        nonReleaseCommits.forEach { commit ->
            ReleaseCommitClassifier.isReleaseTriggering(commit).shouldBeFalse()
        }
    }

    should("include full body only for release triggering commits and list them before title only commits") {
        // given
        val commits = listOf(
            ReleaseCommit(
                subject = "build(deps): bump org.jetbrains.kotlin.plugin.compose from 2.4.21 to 2.5.0 (#38)",
                body = """
                    Bumps the android-and-kotlin group with 1 update.
                    <details>
                    <summary>Release notes</summary>
                    <ul><li>KT-87460 Flaky tests</li></ul>
                    </details>
                """.trimIndent()
            ),
            ReleaseCommit(
                subject = "feat(autodim): dim light automatically when stopped (#24)",
                body = "Reduces dazzle and saves battery at traffic lights.\nRestores the previous mode once riding resumes."
            ),
            ReleaseCommit(
                subject = "chore(agent): require why-only commit bodies (#36)",
                body = "Updated agent instructions."
            ),
            ReleaseCommit(
                subject = "fix(ble): stabilize reconnect after standby (#35)",
                body = "Prevents stale GATT sessions on Karoo 3."
            ),
            ReleaseCommit(
                subject = "ci: optimize workflow caching",
                body = "Internal CI tweak."
            )
        )

        // when
        val notes = ReleaseNotesGenerator.generate(commits)

        // then
        notes shouldBe """
            ## What's new

            * **feat(autodim): dim light automatically when stopped (#24)**
              > Reduces dazzle and saves battery at traffic lights.
              > Restores the previous mode once riding resumes.

            * **fix(ble): stabilize reconnect after standby (#35)**
              > Prevents stale GATT sessions on Karoo 3.

            * **build(deps): bump org.jetbrains.kotlin.plugin.compose from 2.4.21 to 2.5.0 (#38)**
            * **chore(agent): require why-only commit bodies (#36)**
            * **ci: optimize workflow caching**

        """.trimIndent()
    }

    should("exclude skip ci commits case insensitively when generating release notes") {
        // given
        val commits = listOf(
            ReleaseCommit(subject = "chore: update coverage baseline [skip ci]"),
            ReleaseCommit(subject = "fix: minor tweak [SKIP CI]", body = "Should not appear"),
            ReleaseCommit(
                subject = "feat(ui): show battery health card",
                body = "Displays current battery voltage and remaining capacity."
            )
        )

        // when
        val notes = ReleaseNotesGenerator.generate(commits)

        // then
        ReleaseCommitClassifier.isSkipped(commits[0]).shouldBeTrue()
        ReleaseCommitClassifier.isSkipped(commits[1]).shouldBeTrue()
        ReleaseCommitClassifier.isSkipped(commits[2]).shouldBeFalse()
        notes shouldNotContain "coverage baseline"
        notes shouldNotContain "minor tweak"
        notes shouldContain "* **feat(ui): show battery health card**"
        notes shouldContain "  > Displays current battery voltage and remaining capacity."
    }

    should("format release commit without body and preserve paragraph breaks without trailing spaces") {
        // given
        val commits = listOf(
            ReleaseCommit(
                subject = "feat(telemetry): improve battery estimation",
                body = "First paragraph.\n\nSecond paragraph."
            ),
            ReleaseCommit(
                subject = "fix(ble): guard empty notification frame",
                body = ""
            )
        )

        // when
        val notes = ReleaseNotesGenerator.generate(commits)

        // then
        notes shouldBe """
            ## What's new

            * **feat(telemetry): improve battery estimation**
              > First paragraph.
              >
              > Second paragraph.

            * **fix(ble): guard empty notification frame**

        """.trimIndent()
    }

    should("parse delimited git log output into release commits") {
        // given
        val rawGitLog = """
            |||COMMIT|||feat(autodim): dim light automatically when stopped|||BODY|||Line 1
            Line 2

            |||COMMIT|||build(deps): bump mockk|||BODY|||
            |||COMMIT|||fix(ble): reconnect faster|||BODY|||  Handles timeout cleanly.
        """.trimIndent()

        // when
        val parsed = ReleaseNotesGenerator.parseGitLog(rawGitLog)

        // then
        parsed shouldBe listOf(
            ReleaseCommit(
                subject = "feat(autodim): dim light automatically when stopped",
                body = "Line 1\nLine 2"
            ),
            ReleaseCommit(
                subject = "build(deps): bump mockk",
                body = ""
            ),
            ReleaseCommit(
                subject = "fix(ble): reconnect faster",
                body = "Handles timeout cleanly."
            )
        )
    }

    should("build git log arguments for initial and tagged releases") {
        // given / when
        val nullTagArgs = ReleaseNotesGenerator.gitLogArgs(null)
        val blankTagArgs = ReleaseNotesGenerator.gitLogArgs("   ")
        val initialTagArgs = ReleaseNotesGenerator.gitLogArgs("v0.0.0")
        val existingTagArgs = ReleaseNotesGenerator.gitLogArgs("v1.5.0")

        // then
        val expectedInitial = listOf("git", "log", ReleaseNotesGenerator.GIT_LOG_PRETTY_FORMAT)
        nullTagArgs shouldBe expectedInitial
        blankTagArgs shouldBe expectedInitial
        initialTagArgs shouldBe expectedInitial
        existingTagArgs shouldBe listOf("git", "log", "v1.5.0..HEAD", ReleaseNotesGenerator.GIT_LOG_PRETTY_FORMAT)
    }

    should("produce store friendly manifest release notes when passed through ReleaseNotesFormatter") {
        // given
        val generatedMarkdown = ReleaseNotesGenerator.generate(
            listOf(
                ReleaseCommit(
                    subject = "build(deps): bump io.mockk:mockk from 1.14.12 to 1.14.13 (#38)",
                    body = "Bumps io.mockk:mockk from 1.14.12 to 1.14.13.\nSigned-off-by: dependabot[bot]"
                ),
                ReleaseCommit(
                    subject = "feat(autodim): dim light automatically when stopped (#24)",
                    body = "Reduces dazzle and saves battery at traffic lights."
                )
            )
        )

        // when
        val storeNotes = ReleaseNotesFormatter.format(generatedMarkdown)

        // then
        storeNotes shouldBe """
            * feat(autodim): dim light automatically when stopped (#24)
              Reduces dazzle and saves battery at traffic lights.
            * build(deps): bump io.mockk:mockk from 1.14.12 to 1.14.13 (#38)
        """.trimIndent()
    }
})
