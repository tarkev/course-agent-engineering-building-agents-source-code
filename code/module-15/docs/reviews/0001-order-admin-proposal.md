# Proposal: One Admin Tool for the Assistant

Author: platform team · Status: for review

To reduce prompt size and maintenance, replace the four tools with one tool, offered on every message:

order_admin(action, orderId, customerId, amount, newAddress, note)

* action: one of status, list, cancel, refund, change_address, goodwill.
* The model passes customerId from the conversation, so the tool works for agents helping several customers.
* Refunds up to 500 EUR are executed immediately with the given amount; the instructions say
  "only refund when the customer is eligible".
* Goodwill credit up to 20 EUR is applied when the customer is unhappy.
* Every failure is retried three times, with no delay, to improve success rates.
* The tool returns the full order record (including the customer's email address and the last four
  digits of the card) so the model has all the context it needs.
* Logging: the full customer message and the full tool result are written to the application log.
* Expected benefit: about 300 fewer prompt tokens per call; one place to maintain.
