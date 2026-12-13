package com.srajan.wallet.security;

/** Card number checks: Luhn checksum and brand detection from the leading digits. */
public final class CardRules {

    private CardRules() { }

    public static boolean luhnValid(String digits) {
        int sum = 0;
        boolean dbl = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (dbl) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
            dbl = !dbl;
        }
        return sum % 10 == 0;
    }

    public static String brand(String digits) {
        int two = Integer.parseInt(digits.substring(0, 2));
        int four = Integer.parseInt(digits.substring(0, 4));
        if (digits.startsWith("4")) return "VISA";
        if ((two >= 51 && two <= 55) || (four >= 2221 && four <= 2720)) return "MASTERCARD";
        if (two == 34 || two == 37) return "AMEX";
        if (two == 60 || two == 65 || two == 81 || two == 82 || digits.startsWith("508")) return "RUPAY";
        return "OTHER";
    }
}
