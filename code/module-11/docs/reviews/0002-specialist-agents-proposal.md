# Proposal: Specialist Agents for the Order Support Assistant

Author: support operations · Status: for review

The assistant gets questions wrong that need an order and a policy at once (9.10: 11 of 12 policy answers, the
architecture set 7 of 10). Specialists do better than generalists. We propose five agents:

* **Triage agent** (`gemma4:e2b`): reads every message and hands it to one or more specialists. It replaces the
  classifier and the tool policy, which are "routing by hand".
* **Order agent**: `get_order_status`, `list_orders`, `cancel_order`.
* **Returns and refunds agent**: `request_refund` and a new `start_return` tool. Its instructions say: "Start a
  return only within the return window. Decide eligibility from the policy sections."
* **Policy agent**: `search_policy`; answers every question about rules.
* **QA agent**: reads the specialists' answers and rewrites them into one friendly reply. It may correct a
  specialist that refused something the policy allows.

Coordination:

* The agents share a blackboard: a Redis hash per conversation. Any agent may read and write any key. Notes are
  kept for 90 days, so the agents learn each customer's preferences.
* Specialists run in parallel to cut latency.
* Every agent retries a failed model call three times.
* Each agent is its own service with its own traces, so each team owns its dashboards.
* No per-request budgets: agents stop when they are done.

Expected effect: more mixed questions right; "about the same cost, because each agent has a shorter prompt";
lower latency through parallelism. Rollout: replace the current desk in one release.
