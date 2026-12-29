package org.sonarsource.plugins.qiskit.parser.antlr;

import java.util.ArrayDeque;
import java.util.Deque;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.Token;

/** Convert physical newlines to logical lines, delaying indentation until real code. */
abstract class Python3LexerBase extends Lexer {
    private final Deque<Integer> levels = new ArrayDeque<>();
    private final Deque<Token> pending = new ArrayDeque<>();
    private int brackets;
    private int indent;
    private boolean start = true;

    Python3LexerBase(CharStream input) {
        super(input);
        levels.push(0);
    }

    protected boolean atStartOfInput() { return getCharIndex() == 0; }
    protected void openBrace() { brackets++; }
    protected void closeBrace() { brackets--; }

    protected void onNewLine() {
        if (brackets > 0) {
            skip();
            return;
        }
        indent = 0;
        for (char c : getText().toCharArray()) {
            if (c == ' ') indent++;
            if (c == '\t') indent += 8 - indent % 8;
        }
        if (start) skip();
        start = true;
    }

    @Override public Token nextToken() {
        if (!pending.isEmpty()) return pending.remove();
        Token token = super.nextToken();
        if (token.getType() == Python3Lexer.NEWLINE) return token;
        boolean eof = token.getType() == Token.EOF;
        if (eof) {
            if (!start) insert(Python3Lexer.NEWLINE, token);
            indent = 0;
        }
        if (start || eof) {
            if (indent > levels.peek()) {
                levels.push(indent);
                insert(Python3Lexer.INDENT, token);
            } else {
                while (levels.peek() > indent) {
                    levels.pop();
                    insert(Python3Lexer.DEDENT, token);
                }
                if (levels.peek() != indent) {
                    getErrorListenerDispatch().syntaxError(this, token, token.getLine(),
                        token.getCharPositionInLine(), "Inconsistent indentation", null);
                }
            }
        }
        start = eof;
        pending.add(token);
        return pending.remove();
    }

    private void insert(int type, Token anchor) {
        int at = anchor.getStartIndex();
        pending.add(getTokenFactory().create(_tokenFactorySourcePair, type, "",
            DEFAULT_TOKEN_CHANNEL, at, at - 1, anchor.getLine(), anchor.getCharPositionInLine()));
    }
}
