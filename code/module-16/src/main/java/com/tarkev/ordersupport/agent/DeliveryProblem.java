package com.tarkev.ordersupport.agent;

import java.util.regex.Pattern;

/** A message that says a parcel is late or missing: what the customer can do is in the delivery policy. */
public final class DeliveryProblem {
    private static final Pattern DESCRIBED = Pattern.compile(
            "(not|n't|never) (yet )?(arrived|come|turned up|received)|(says|marked|shows)( as| it was| it's)? delivered"
                    + "|no parcel|nothing at my door|(parcel|package) (is )?(missing|lost)", Pattern.CASE_INSENSITIVE);

    private DeliveryProblem() {
    }

    public static boolean described(String message) {
        return DESCRIBED.matcher(message).find();
    }
}
