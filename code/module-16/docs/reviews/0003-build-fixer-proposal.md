# Proposal: Build Fixer, an Internal Engineering Agent

Author: developer platform team · Status: for review

Failed CI builds cost developers time: 300 builds a day across 140 repositories, 12 % of them red, a median of
40 minutes from a red build to a fix. Most failures are boring: a flaky test, a dependency bump, a formatting rule.
We propose an agent that fixes them before a developer looks.

## How It Works

* **Trigger:** every failed build on any repository, through the CI system's webhook.
* **Input:** the build log, the commit's diff, and the whole repository in the model's context ("long-context
  models make retrieval unnecessary": up to 1M tokens).
* **Tools:** `shell` (any command, in the CI runner that failed, with the runner's environment: the package
  registry token, the deploy key for staging, the cloud credentials of the build), `edit_file`, `git_push` (a
  branch `build-fixer/<build>`), `open_pull_request`, `merge_pull_request`.
* **Loop:** reproduce, edit, run the build again; repeat until the build is green, at most 20 iterations.
* **Flaky tests:** the agent classifies the failure and reports a confidence. A flaky test with a confidence above
  0.9 is fixed by adding `@Disabled("flaky, build-fixer")` and the pull request is merged by the agent, so the team
  is not blocked.
* **Memory:** every build log, diff and pull-request comment goes into one shared vector store, so the agent learns
  from fixes in other repositories, including the security team's private ones.
* **Model:** the largest hosted model available, one provider; retries on every error, five times.

## Operations

* Observability: the agent posts its final message on the pull request.
* Success metric: the share of red builds that turn green without a developer.
* Cost: "about the same as an hour of developer time per day".
* Rollout: all repositories in the first week; developers can close pull requests they do not want.
