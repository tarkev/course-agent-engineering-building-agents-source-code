# API Contract: Order Support Assistant

Version 1, 13.01 (2026-10-28). The one caller is the shop's chat backend, which authenticates customers and passes the customer id in `X-Customer-Id`.

## Endpoints

| Request | Waits? | Answers |
| --- | --- | --- |
| `POST /conversations/{id}/messages` with `Idempotency-Key` | Yes, up to the route's deadline (at most 12 s) | 200 with the answer; 202 with `Location` if the same key is still running; 404 for another customer's conversation; 503 with `Retry-After` when the conversation store is down |
| `GET /conversations/{id}/messages/{key}` | No | 200 with the answer; 202 with `Retry-After: 2` while running; 404 if unknown or another customer's |
| Returns: `request_refund` with `sending_back` | No: a Temporal workflow | The case id at once; the customer is notified at each step (8.07) |

## The Caller's Duties

* One key per customer message, chosen before the first attempt and reused on every retry of that message; never reused for another message.
* Timeout 15 s: longer than the longest deadline (12 s), so a healthy request is never abandoned.
* After a timeout or a connection error: one retry with the same key, then `GET` every `Retry-After` seconds until 200, for at most a minute; then tell the customer the answer will follow.
* No streaming: an answer is sent whole, after the answer check (9.09).

## The Service's Duties

* A key runs the assistant at most once while its first attempt is alive; an attempt silent for 24 s (twice the longest deadline) is taken over by the next retry.
* A failed attempt (store down, error) leaves no record: the retry runs again.
* Keys and answers are deleted with their conversation (9.03).
* At most two messages run at once (13.02); a message that finds no slot within 2 s gets 503 with `Retry-After: 2`, before any work, and the caller retries it with the same key.
