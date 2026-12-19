import jetbrains.buildServer.configs.kotlin.*
import jetbrains.buildServer.configs.kotlin.buildFeatures.perfmon
import jetbrains.buildServer.configs.kotlin.buildSteps.script
import jetbrains.buildServer.configs.kotlin.triggers.finishBuildTrigger
import jetbrains.buildServer.configs.kotlin.triggers.vcs

/*
 * Triptyque's builds on TeamCity (http://bender:8111), kept with the code (README "Continuous integration").
 * Build runs every check on each push to main; Deploy then rebuilds the container on Bender, starting it only if
 * it was running; Stop and Start switch Triptyque on Bender off and on, e.g. while testing a local instance.
 */

version = "2025.11"

project {
    buildType(Build)
    buildType(Deploy)
    buildType(Stop)
    buildType(Start)
}

/** Picks `docker compose` (v2) where the agent has it, else `docker-compose` (v1); Triptyque's compose project. */
private const val COMPOSE = """
set -eu
export COMPOSE_PROJECT_NAME=triptyque
if docker compose version >/dev/null 2>&1; then dc="docker compose"; else dc="docker-compose"; fi
running() { [ -n "${'$'}(docker ps -q --filter label=com.docker.compose.project=triptyque --filter status=running)" ]; }
"""

object Build : BuildType({
    name = "Build and test"
    description = "Server tests, then the frontend's lint, type check, tests and build"

    vcs { root(DslContext.settingsRoot) }

    params {
        param("env.JAVA_HOME", "%env.JDK_21_0%")
    }

    steps {
        script {
            name = "Server tests"
            scriptContent = "./gradlew :server:test --no-daemon -Djava.awt.headless=true"
        }
        script {
            name = "Frontend checks"
            scriptContent = """
                set -eu
                cd frontend
                npm ci
                npm run lint
                npm run check
                npm test
                npm run build
            """.trimIndent()
            dockerImage = "node:22-bookworm-slim"
        }
    }

    triggers {
        vcs { branchFilter = "+:<default>" }
    }

    features {
        perfmon {}
    }

    failureConditions {
        executionTimeoutMin = 30
    }
})

object Deploy : BuildType({
    name = "Deploy to Bender"
    description = "Rebuilds Triptyque's container; starts it only if it was running (stopped stays stopped)"
    maxRunningBuilds = 1

    vcs { root(DslContext.settingsRoot) }

    steps {
        script {
            name = "Build the image, and restart Triptyque if it was running"
            scriptContent = COMPOSE + """
                ${'$'}dc build
                if running; then
                  ${'$'}dc up -d
                  echo "Deployed: Triptyque is running the new build"
                else
                  ${'$'}dc up --no-start
                  echo "Built: Triptyque was stopped, so it stays stopped (run Start to switch it on)"
                fi
            """.trimIndent()
        }
    }

    dependencies {
        snapshot(Build) { onDependencyFailure = FailureAction.FAIL_TO_START }
    }

    triggers {
        finishBuildTrigger {
            buildType = "${Build.id}"
            successfulOnly = true
            branchFilter = "+:<default>"
        }
    }
})

object Stop : BuildType({
    name = "Stop Triptyque on Bender"
    description = "Switches Triptyque on Bender off, e.g. while testing a local instance; Start switches it on again"
    maxRunningBuilds = 1

    vcs { root(DslContext.settingsRoot) }

    steps {
        script {
            name = "Stop"
            scriptContent = COMPOSE + """
                ${'$'}dc stop
                echo "Stopped"
            """.trimIndent()
        }
    }
})

object Start : BuildType({
    name = "Start Triptyque on Bender"
    description = "Switches Triptyque on Bender on (making its container from the last build if there is none yet)"
    maxRunningBuilds = 1

    vcs { root(DslContext.settingsRoot) }

    steps {
        script {
            name = "Start"
            scriptContent = COMPOSE + """
                ${'$'}dc up -d
                echo "Started: http://bender:8090"
            """.trimIndent()
        }
    }
})
