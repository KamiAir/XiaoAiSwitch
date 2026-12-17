package io.github.xiaoaiswitch.core;

/**
 * Rewrites TeX delimiters that the assistant's native Markdown renderer does not recognize.
 *
 * <p>The native renderer understands single-dollar inline math ({@code $...$}, which may span
 * lines) and legacy dollar-dollar blocks ({@code $$...$$} starting at column zero).  Models often
 * emit {@code \(...\)} / {@code \[...\]} instead; Markdown then consumes the backslashes before
 * {@code (} or {@code [} and the formula leaks as plain text.  This class converts those
 * delimiters before text reaches the card while leaving code spans, existing dollar math and
 * ordinary Markdown alone.</p>
 *
 * <p>{@link Stream} keeps the small amount of undecided tail (backslash runs, backtick runs,
 * fence prefixes and block boundary spacing) between deltas so that concatenating the output of
 * any push/finish partition equals {@link #normalize(String)} of the full text.</p>
 */
public final class LatexText {
    private LatexText() {}

    /** Normalizes a complete answer, e.g. a non-streamed Toast card. */
    public static String normalize(String text) {
        if (text == null || text.isEmpty()) return text == null ? "" : text;
        Stream stream = new Stream();
        return stream.push(text) + stream.finish();
    }

    /** Incremental normalizer for streamed cards. */
    public static final class Stream {
        private enum State { NORMAL, INLINE_MATH, BLOCK_MATH, FENCE, INLINE_CODE, INDENTED }

        private final StringBuilder out = new StringBuilder();
        private final StringBuilder pending = new StringBuilder();
        private State state = State.NORMAL;

        private boolean atLineStart = true;
        private boolean lineOnlySpaces = true;
        private boolean lineHasText;
        private int lineIndent;
        private boolean previousLineHadText;

        private boolean afterBlockOpen;
        private boolean afterBlockClose;

        private char fenceChar;
        private int fenceLength;
        private boolean fenceFirstLine;
        private boolean fenceLineStart;
        private int inlineTicks;

        /** Feeds a text delta and returns only the newly normalized suffix. */
        public String push(String delta) {
            if (delta == null || delta.isEmpty()) return "";
            int start = out.length();
            pending.append(delta);
            parse(false);
            return out.substring(start);
        }

        /** Flushes any remaining normalization state; call once when the answer ends. */
        public String finish() {
            int start = out.length();
            parse(true);
            if (afterBlockOpen || afterBlockClose || pending.length() > 0) {
                // parse(true) normally resolves everything; be defensive about malformed tails.
                afterBlockOpen = false;
                afterBlockClose = false;
                if (pending.length() > 0) {
                    write(pending.toString());
                    pending.setLength(0);
                }
            }
            return out.substring(start);
        }

        private void parse(boolean end) {
            while (true) {
                if (afterBlockOpen || afterBlockClose) {
                    if (!blockBoundary(end)) {
                        if (!end) return;
                        return;
                    }
                    if (pending.length() == 0 && !end) return;
                    continue;
                }
                if (pending.length() == 0) return;
                boolean progress;
                switch (state) {
                    case NORMAL: progress = normal(end); break;
                    case INLINE_MATH: progress = inlineMath(end); break;
                    case BLOCK_MATH: progress = blockMath(end); break;
                    case FENCE: progress = fence(end); break;
                    case INLINE_CODE: progress = inlineCode(end); break;
                    default: progress = indented(); break;
                }
                if (!progress) return;
            }
        }

        /** Resolves the newline required after an opening or closing display block. */
        private boolean blockBoundary(boolean end) {
            boolean closing = afterBlockClose;
            int length = pending.length();
            if (length == 0) {
                if (!end) return false;
                afterBlockOpen = false;
                afterBlockClose = false;
                return true;
            }
            int spaces = 0;
            while (spaces < length && (pending.charAt(spaces) == ' ' || pending.charAt(spaces) == '\t')) spaces++;
            if (spaces == length) {
                if (!end) return false;
                // A legacy $$ closing fence must end its line with $$; drop trailing spaces.
                pending.setLength(0);
                afterBlockOpen = false;
                afterBlockClose = false;
                return true;
            }
            if (pending.charAt(spaces) == '\n') {
                // Drop spaces between $$ and the newline so the fence line is exactly $$.
                write('\n');
                consume(spaces + 1);
                afterBlockOpen = false;
                afterBlockClose = false;
                atLineStart = true;
            } else {
                write('\n');
                afterBlockOpen = false;
                afterBlockClose = false;
                atLineStart = closing;
            }
            return true;
        }

        private boolean normal(boolean end) {
            boolean progress = false;
            while (pending.length() > 0) {
                if (atLineStart) {
                    int length = pending.length();
                    int spaces = 0;
                    while (spaces < length && spaces < 4 && pending.charAt(spaces) == ' ') spaces++;
                    if (spaces == 4) {
                        write(pending.substring(0, 4));
                        consume(4);
                        state = State.INDENTED;
                        atLineStart = false;
                        return true;
                    }
                    if (spaces == length) {
                        if (!end) return progress;
                        write(pending.toString());
                        pending.setLength(0);
                        atLineStart = false;
                        return true;
                    }
                    char c = pending.charAt(spaces);
                    if (c == '`' || c == '~') {
                        int run = 0;
                        int index = spaces;
                        while (index < length && pending.charAt(index) == c) {
                            run++;
                            index++;
                        }
                        if (index == length && !end) return progress;
                        if (run >= 3) {
                            write(pending.substring(0, index));
                            consume(index);
                            state = State.FENCE;
                            fenceChar = c;
                            fenceLength = run;
                            fenceFirstLine = true;
                            fenceLineStart = false;
                            atLineStart = false;
                            return true;
                        }
                        write(pending.substring(0, index));
                        consume(index);
                        atLineStart = false;
                        if (c == '`') {
                            state = State.INLINE_CODE;
                            inlineTicks = run;
                        }
                        return true;
                    }
                    if (spaces > 0) {
                        write(pending.substring(0, spaces));
                        consume(spaces);
                    }
                    atLineStart = false;
                    progress = true;
                    continue;
                }

                char c = pending.charAt(0);
                if (c == '\\') {
                    int length = pending.length();
                    int run = 0;
                    while (run < length && pending.charAt(run) == '\\') run++;
                    if (run == length && !end) return progress;
                    if (run == length) {
                        write(pending.substring(0, run));
                        consume(run);
                        atLineStart = false;
                        progress = true;
                        continue;
                    }
                    char next = pending.charAt(run);
                    if (next == '(' || next == '[' || next == ')' || next == ']') {
                        if (run % 2 == 0) {
                            write(pending.substring(0, run));
                            consume(run);
                            progress = true;
                            continue;
                        }
                        if (next == '(') {
                            if (run > 1) write(pending.substring(0, run - 1));
                            consume(run + 1);
                            write('$');
                            state = State.INLINE_MATH;
                            atLineStart = false;
                            progress = true;
                            return true;
                        }
                        if (next == '[') {
                            if (run > 1) write(pending.substring(0, run - 1));
                            consume(run + 1);
                            openBlock();
                            state = State.BLOCK_MATH;
                            atLineStart = false;
                            progress = true;
                            return true;
                        }
                        // A closer without an opener: keep it literal instead of emitting a stray $.
                        write(pending.substring(0, run));
                        consume(run);
                        progress = true;
                        continue;
                    }
                    write(pending.substring(0, run));
                    consume(run);
                    progress = true;
                    if (run % 2 == 1 && next == '`') {
                        // Escaped backtick must not open an inline code span.
                        write('`');
                        consume(1);
                    }
                    continue;
                }
                if (c == '`') {
                    int length = pending.length();
                    int run = 0;
                    while (run < length && pending.charAt(run) == '`') run++;
                    if (run == length && !end) return progress;
                    write(pending.substring(0, run));
                    consume(run);
                    state = State.INLINE_CODE;
                    inlineTicks = run;
                    atLineStart = false;
                    progress = true;
                    return true;
                }
                if (c == '\n') {
                    write('\n');
                    consume(1);
                    atLineStart = true;
                    progress = true;
                    continue;
                }
                int length = pending.length();
                int index = 1;
                while (index < length) {
                    char value = pending.charAt(index);
                    if (value == '\\' || value == '`' || value == '\n') break;
                    index++;
                }
                write(pending.substring(0, index));
                consume(index);
                atLineStart = false;
                progress = true;
            }
            return progress;
        }

        private boolean inlineMath(boolean end) {
            boolean progress = false;
            while (pending.length() > 0) {
                char c = pending.charAt(0);
                if (c == '\\') {
                    int length = pending.length();
                    int run = 0;
                    while (run < length && pending.charAt(run) == '\\') run++;
                    if (run == length && !end) return progress;
                    if (run == length) {
                        write(pending.substring(0, run));
                        consume(run);
                        progress = true;
                        continue;
                    }
                    char next = pending.charAt(run);
                    if (run % 2 == 1 && next == ')') {
                        if (run > 1) write(pending.substring(0, run - 1));
                        consume(run + 1);
                        write('$');
                        state = State.NORMAL;
                        atLineStart = false;
                        return true;
                    }
                    write(pending.substring(0, run));
                    consume(run);
                    progress = true;
                    continue;
                }
                if (c == '\n') {
                    write('\n');
                    consume(1);
                    atLineStart = true;
                    progress = true;
                    continue;
                }
                int length = pending.length();
                int index = 1;
                while (index < length) {
                    char value = pending.charAt(index);
                    if (value == '\\' || value == '\n') break;
                    index++;
                }
                write(pending.substring(0, index));
                consume(index);
                progress = true;
            }
            return progress;
        }

        private boolean blockMath(boolean end) {
            boolean progress = false;
            while (pending.length() > 0) {
                char c = pending.charAt(0);
                if (c == '\\') {
                    int length = pending.length();
                    int run = 0;
                    while (run < length && pending.charAt(run) == '\\') run++;
                    if (run == length && !end) return progress;
                    if (run == length) {
                        write(pending.substring(0, run));
                        consume(run);
                        progress = true;
                        continue;
                    }
                    char next = pending.charAt(run);
                    if (run % 2 == 1 && next == ']') {
                        if (run > 1) write(pending.substring(0, run - 1));
                        consume(run + 1);
                        closeBlock();
                        state = State.NORMAL;
                        progress = true;
                        return true;
                    }
                    write(pending.substring(0, run));
                    consume(run);
                    progress = true;
                    continue;
                }
                if (c == '\n') {
                    write('\n');
                    consume(1);
                    atLineStart = true;
                    progress = true;
                    continue;
                }
                int length = pending.length();
                int index = 1;
                while (index < length) {
                    char value = pending.charAt(index);
                    if (value == '\\' || value == '\n') break;
                    index++;
                }
                write(pending.substring(0, index));
                consume(index);
                progress = true;
            }
            return progress;
        }

        private boolean inlineCode(boolean end) {
            boolean progress = false;
            while (pending.length() > 0) {
                char c = pending.charAt(0);
                if (c == '`') {
                    int length = pending.length();
                    int run = 0;
                    while (run < length && pending.charAt(run) == '`') run++;
                    if (run == length && !end) return progress;
                    write(pending.substring(0, run));
                    consume(run);
                    progress = true;
                    if (run == inlineTicks) {
                        state = State.NORMAL;
                        atLineStart = false;
                        return true;
                    }
                    continue;
                }
                if (c == '\n') {
                    write('\n');
                    consume(1);
                    atLineStart = true;
                    progress = true;
                    continue;
                }
                int length = pending.length();
                int index = 1;
                while (index < length) {
                    char value = pending.charAt(index);
                    if (value == '`' || value == '\n') break;
                    index++;
                }
                write(pending.substring(0, index));
                consume(index);
                progress = true;
            }
            return progress;
        }

        private boolean fence(boolean end) {
            boolean progress = false;
            while (pending.length() > 0) {
                if (fenceFirstLine) {
                    int length = pending.length();
                    int index = 0;
                    while (index < length && pending.charAt(index) != '\n') index++;
                    if (index == length) {
                        if (!end) return progress;
                        write(pending.substring(0, index));
                        consume(index);
                        progress = true;
                        continue;
                    }
                    write(pending.substring(0, index + 1));
                    consume(index + 1);
                    fenceFirstLine = false;
                    fenceLineStart = true;
                    atLineStart = false;
                    progress = true;
                    continue;
                }
                if (fenceLineStart) {
                    if (!fenceClosing(end)) {
                        if (!progress) return false;
                        return true;
                    }
                    progress = true;
                    if (state != State.FENCE) return true;
                    continue;
                }
                char c = pending.charAt(0);
                if (c == '\n') {
                    write('\n');
                    consume(1);
                    fenceLineStart = true;
                    progress = true;
                    continue;
                }
                int length = pending.length();
                int index = 1;
                while (index < length && pending.charAt(index) != '\n') index++;
                write(pending.substring(0, index));
                consume(index);
                progress = true;
            }
            return progress;
        }

        /** Tests whether the current fenced-code line is the closing fence. */
        private boolean fenceClosing(boolean end) {
            int length = pending.length();
            int spaces = 0;
            while (spaces < length && spaces < 4 && pending.charAt(spaces) == ' ') spaces++;
            if (spaces == 4) {
                write(pending.substring(0, 4));
                consume(4);
                fenceLineStart = false;
                return true;
            }
            if (spaces == length) {
                if (!end) return false;
                write(pending.toString());
                pending.setLength(0);
                fenceLineStart = false;
                return true;
            }
            char c = pending.charAt(spaces);
            if (c != fenceChar) {
                if (spaces > 0) {
                    write(pending.substring(0, spaces));
                    consume(spaces);
                }
                fenceLineStart = false;
                return true;
            }
            int index = spaces;
            while (index < length && pending.charAt(index) == c) index++;
            int run = index - spaces;
            if (run < fenceLength) {
                if (index == length && !end) return false;
                write(pending.substring(0, index));
                consume(index);
                fenceLineStart = false;
                return true;
            }
            int tail = index;
            while (tail < length && (pending.charAt(tail) == ' ' || pending.charAt(tail) == '\t')) tail++;
            if (tail == length) {
                if (!end) return false;
                write(pending.substring(0, tail));
                consume(tail);
                state = State.NORMAL;
                fenceLineStart = false;
                atLineStart = false;
                return true;
            }
            if (pending.charAt(tail) == '\n') {
                write(pending.substring(0, tail + 1));
                consume(tail + 1);
                state = State.NORMAL;
                fenceLineStart = false;
                fenceFirstLine = false;
                atLineStart = true;
                return true;
            }
            write(pending.substring(0, index));
            consume(index);
            fenceLineStart = false;
            return true;
        }

        private boolean indented() {
            boolean progress = false;
            while (pending.length() > 0) {
                int length = pending.length();
                int index = 0;
                while (index < length && pending.charAt(index) != '\n') index++;
                if (index > 0) {
                    write(pending.substring(0, index));
                    consume(index);
                    progress = true;
                }
                if (pending.length() > 0 && pending.charAt(0) == '\n') {
                    write('\n');
                    consume(1);
                    state = State.NORMAL;
                    atLineStart = true;
                    progress = true;
                    return true;
                }
            }
            return progress;
        }

        /** Opens a column-zero legacy display block; {@code $$} must start the line. */
        private void openBlock() {
            if (out.length() == 0) {
                // already at the beginning of the first line
            } else if (!lineOnlySpaces) {
                write('\n');
                write('\n');
            } else if (lineIndent > 0) {
                write('\n');
            } else if (previousLineHadText) {
                write('\n');
            }
            write('$');
            write('$');
            afterBlockOpen = true;
        }

        /** Closes a display block on its own column-zero line. */
        private void closeBlock() {
            if (!lineOnlySpaces || lineIndent > 0) write('\n');
            write('$');
            write('$');
            afterBlockClose = true;
        }

        private void consume(int count) {
            pending.delete(0, count);
        }

        private void write(String text) {
            for (int index = 0; index < text.length(); index++) write(text.charAt(index));
        }

        private void write(char value) {
            out.append(value);
            if (value == '\n') {
                previousLineHadText = lineHasText;
                lineOnlySpaces = true;
                lineHasText = false;
                lineIndent = 0;
            } else if (lineOnlySpaces && (value == ' ' || value == '\t')) {
                lineIndent++;
            } else {
                lineOnlySpaces = false;
                lineHasText = true;
            }
        }
    }
}
