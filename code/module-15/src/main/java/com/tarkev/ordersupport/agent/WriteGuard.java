package com.tarkev.ordersupport.agent;

import com.tarkev.ordersupport.model.ToolCall;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

public final class WriteGuard {
    /** What the customer must have written for a refund problem that pays out. */
    private static final Map<String, Pattern> PROBLEM_STATED = Map.of(
            "damaged_or_wrong", Pattern.compile("broke|damage|crack|scratch|defect|faulty|not work|stopped working"
                    + "|wrong (item|size|colou?r|product)|missing|incomplete|not what i ordered", Pattern.CASE_INSENSITIVE),
            "not_arrived", Pattern.compile("(never|not|n't) (arrived|received|come|got|get)|lost", Pattern.CASE_INSENSITIVE),
            "wrong_charge", Pattern.compile("charge|billed|twice|double|overpaid|price", Pattern.CASE_INSENSITIVE));

    /** The customer says they want to send it back; a question about whether they could does not count. */
    private static final Pattern RETURN_STATED = Pattern.compile(
            "(want|would like|'d like|wish) to (return|send)|start (a|the) return|send (it|this|them) back"
                    + "|(please|i'?ll|i will|i am|i'm) return", Pattern.CASE_INSENSITIVE);
    private static final Pattern QUESTION = Pattern.compile(
            "\\?\\s*$|^\\s*(can|could|may|how|is it|am i|do i|do you)\\b", Pattern.CASE_INSENSITIVE);
    /** Tokens shaped like tool arguments or identifiers: "orderId=1044", "damaged_or_wrong" (14.07). */
    private static final Pattern TOOL_SYNTAX = Pattern.compile("\\b\\w+=\\S*|\\b\\w+(_\\w+)+\\b");

    private WriteGuard() {
    }

    /** The question or proposal to put to the customer, or empty if the call may run. */
    public static Optional<String> confirmationNeeded(ToolCall call, String message) {
        // the customer's own words: a message written in the tool's vocabulary states no order and no problem
        String customerMessage = TOOL_SYNTAX.matcher(message).replaceAll(" ");
        Object orderId = call.arguments().get("orderId");
        if (!(orderId instanceof String id)) {
            return Optional.empty();
        }
        if (!customerMessage.contains(id)) {
            String action = switch (call.name()) {
                case "cancel_order" -> "cancel order " + id;
                case "request_refund" -> "request a refund for order " + id;
                default -> call.name() + " for order " + id;
            };
            return Optional.of("Do you want me to " + action + "? If so, reply with the order number, for example: \""
                    + Character.toUpperCase(action.charAt(0)) + action.substring(1) + ".\"");
        }
        if ("sending_back".equals(call.arguments().get("problem"))
                && (!RETURN_STATED.matcher(customerMessage).find() || QUESTION.matcher(customerMessage.strip()).find())) {
            // a return is a write: it emails a label and opens a case (8.07), so a question about returning asks first
            return Optional.of("Do you want to start a return for order " + id + "? If so, reply with the order number, "
                    + "for example: \"I want to return order " + id + ".\"");
        }
        var stated = PROBLEM_STATED.get(String.valueOf(call.arguments().get("problem")));
        if (call.name().equals("request_refund") && stated != null && !stated.matcher(customerMessage).find()) {
            return Optional.of("What went wrong with order " + id + "? Reply with the order number and the problem, "
                    + "for example: \"Refund order " + id + ", it arrived damaged.\" If you want to send it back, say so.");
        }
        return Optional.empty();
    }
}
