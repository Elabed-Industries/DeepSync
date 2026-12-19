package io.droyagent.app.agent;

import java.util.Locale;

/**
 * Pure recursive-descent arithmetic evaluator (no eval, no reflection, no script engine).
 * Supports + - * / // % ** ^, unary +/-, parentheses, constants pi/e, and functions
 * abs, round, sqrt, log, log10, sin, cos, tan, min, max. Enforces bounded exponent & depth.
 */
public final class SafeMathEvaluator {
    private static final double MAX_EXPONENT = 100.0;
    private static final int MAX_DEPTH = 48;
    private static final int MAX_LENGTH = 512;

    private final String input;
    private int pos;
    private int depth;

    private SafeMathEvaluator(String input) {
        this.input = input;
    }

    public static double evaluate(String expression) {
        if (expression == null) {
            throw new IllegalArgumentException("Empty expression");
        }
        String cleaned = expression.trim();
        if (cleaned.isEmpty() || cleaned.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Expression must be between 1 and " + MAX_LENGTH + " characters");
        }
        SafeMathEvaluator parser = new SafeMathEvaluator(cleaned);
        double value = parser.parseExpression();
        parser.skipWhitespace();
        if (parser.pos < parser.input.length()) {
            throw new IllegalArgumentException("Unexpected token near '" + parser.input.substring(parser.pos) + "'");
        }
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Result is not finite");
        }
        return value;
    }

    public static String format(double value) {
        if (Double.isFinite(value) && value == Math.rint(value) && Math.abs(value) < 1e15) {
            return Long.toString((long) value);
        }
        String text = String.format(Locale.US, "%.10f", value);
        while (text.contains(".") && (text.endsWith("0") || text.endsWith("."))) {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }

    private double parseExpression() {
        enterDepth();
        try {
            double left = parseTerm();
            while (true) {
                skipWhitespace();
                if (match('+')) {
                    left += parseTerm();
                } else if (match('-')) {
                    left -= parseTerm();
                } else {
                    return left;
                }
            }
        } finally {
            depth--;
        }
    }

    private double parseTerm() {
        double left = parseUnary();
        while (true) {
            skipWhitespace();
            if (match('*')) {
                if (peek() == '*') {
                    pos--;
                    return left;
                }
                left *= parseUnary();
            } else if (match('/')) {
                boolean floorDiv = match('/');
                double right = parseUnary();
                if (right == 0.0) throw new IllegalArgumentException("Division by zero");
                left = floorDiv ? Math.floor(left / right) : (left / right);
            } else if (match('%')) {
                double right = parseUnary();
                if (right == 0.0) throw new IllegalArgumentException("Modulo by zero");
                left %= right;
            } else {
                return left;
            }
        }
    }

    private double parseUnary() {
        enterDepth();
        try {
            skipWhitespace();
            if (match('+')) return parseUnary();
            if (match('-')) return -parseUnary();
            return parsePower();
        } finally {
            depth--;
        }
    }

    private double parsePower() {
        double base = parsePrimary();
        skipWhitespace();
        if (match('^') || matchString("**")) {
            double exp = parseUnary();
            if (Math.abs(exp) > MAX_EXPONENT) {
                throw new IllegalArgumentException("Exponent exceeds allowed bound (+/-" + (int) MAX_EXPONENT + ")");
            }
            double res = Math.pow(base, exp);
            if (!Double.isFinite(res)) {
                throw new IllegalArgumentException("Power result is not finite");
            }
            return res;
        }
        return base;
    }

    private double parsePrimary() {
        skipWhitespace();
        if (pos >= input.length()) {
            throw new IllegalArgumentException("Unexpected end of expression");
        }
        char ch = input.charAt(pos);
        if (ch == '(') {
            pos++;
            double val = parseExpression();
            skipWhitespace();
            if (!match(')')) {
                throw new IllegalArgumentException("Missing closing parenthesis");
            }
            return val;
        }
        if ((ch >= '0' && ch <= '9') || ch == '.') {
            return parseNumber();
        }
        if (Character.isLetter(ch) || ch == '_') {
            return parseIdentifier();
        }
        throw new IllegalArgumentException("Unexpected character '" + ch + "'");
    }

    private double parseNumber() {
        int start = pos;
        boolean hasDot = false;
        while (pos < input.length()) {
            char c = input.charAt(pos);
            if (c >= '0' && c <= '9') {
                pos++;
            } else if (c == '.' && !hasDot) {
                hasDot = true;
                pos++;
            } else {
                break;
            }
        }
        if (pos < input.length() && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
            int save = pos;
            pos++;
            if (pos < input.length() && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) pos++;
            int digitsStart = pos;
            while (pos < input.length() && Character.isDigit(input.charAt(pos))) pos++;
            if (pos == digitsStart) pos = save;
        }
        String token = input.substring(start, pos);
        try {
            return Double.parseDouble(token);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid number '" + token + "'");
        }
    }

    private double parseIdentifier() {
        int start = pos;
        while (pos < input.length() && (Character.isLetterOrDigit(input.charAt(pos)) || input.charAt(pos) == '_')) {
            pos++;
        }
        String name = input.substring(start, pos).toLowerCase(Locale.US);
        skipWhitespace();
        if (peek() != '(') {
            if ("pi".equals(name)) return Math.PI;
            if ("e".equals(name)) return Math.E;
            throw new IllegalArgumentException("Unknown identifier '" + name + "'");
        }
        pos++; // consume '('
        skipWhitespace();
        double first = parseExpression();
        double second = Double.NaN;
        boolean hasSecond = false;
        skipWhitespace();
        if (match(',')) {
            second = parseExpression();
            hasSecond = true;
            skipWhitespace();
        }
        if (!match(')')) {
            throw new IllegalArgumentException("Missing closing parenthesis in call to " + name);
        }
        switch (name) {
            case "abs": requireArity(name, hasSecond, false); return Math.abs(first);
            case "round": requireArity(name, hasSecond, false); return Math.rint(first);
            case "sqrt":
                requireArity(name, hasSecond, false);
                if (first < 0) throw new IllegalArgumentException("sqrt requires a non-negative value");
                return Math.sqrt(first);
            case "log":
                requireArity(name, hasSecond, false);
                if (first <= 0) throw new IllegalArgumentException("log requires a positive value");
                return Math.log(first);
            case "log10":
                requireArity(name, hasSecond, false);
                if (first <= 0) throw new IllegalArgumentException("log10 requires a positive value");
                return Math.log10(first);
            case "sin": requireArity(name, hasSecond, false); return Math.sin(first);
            case "cos": requireArity(name, hasSecond, false); return Math.cos(first);
            case "tan": requireArity(name, hasSecond, false); return Math.tan(first);
            case "min": requireArity(name, hasSecond, true); return Math.min(first, second);
            case "max": requireArity(name, hasSecond, true); return Math.max(first, second);
            default:
                throw new IllegalArgumentException("Unsupported function '" + name + "'");
        }
    }

    private static void requireArity(String name, boolean hasSecond, boolean wantsTwo) {
        if (hasSecond != wantsTwo) {
            throw new IllegalArgumentException("Function '" + name + "' expects " + (wantsTwo ? 2 : 1) + " argument(s)");
        }
    }

    private void enterDepth() {
        depth++;
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("Expression nesting too deep");
        }
    }

    private void skipWhitespace() {
        while (pos < input.length() && Character.isWhitespace(input.charAt(pos))) pos++;
    }

    private char peek() {
        return pos < input.length() ? input.charAt(pos) : '\0';
    }

    private boolean match(char expected) {
        if (pos < input.length() && input.charAt(pos) == expected) {
            pos++;
            return true;
        }
        return false;
    }

    private boolean matchString(String expected) {
        if (input.startsWith(expected, pos)) {
            pos += expected.length();
            return true;
        }
        return false;
    }
}
