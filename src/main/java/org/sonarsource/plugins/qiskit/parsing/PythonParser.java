package org.sonarsource.plugins.qiskit.parsing;

import org.sonarsource.plugins.qiskit.parser.antlr.*;
import java.util.ArrayList;
import java.util.List;
import org.antlr.v4.runtime.*;
import static org.sonarsource.plugins.qiskit.parsing.ParseResult.Kind.*;
import org.sonarsource.plugins.qiskit.parsing.ParseResult.*;
import org.sonarsource.plugins.qiskit.parsing.SourceDocument.Span;

/** Stateless entry point. Parse a complete file without evaluating Python. */
public final class PythonParser {
    static final int MAX_CHARS = 512 * 1024;
    static final int MAX_TOKENS = 50_000;
    static final int MAX_DEPTH = 256;

    public ParseResult parse(SourceDocument source) {
        Span origin = new Span(source.id, 0, 0, 1, 0);
        if (source.text.length() > MAX_CHARS) return limit(origin, "Source size");
        CharStream input = CharStreams.fromString(source.text);
        BaseErrorListener errors = new BaseErrorListener() {
            @Override public void syntaxError(Recognizer<?, ?> recognizer, Object symbol, int line,
                    int column, String message, RecognitionException cause) {
                int at = symbol instanceof Token ? ((Token) symbol).getStartIndex() : input.index();
                throw new Stop(Problem.SYNTAX, new Span(source.id, at, at, line, column), message);
            }
        };
        Python3Lexer lexer = new Python3Lexer(input) {
            private int count;

            @Override public Token nextToken() {
                Token t = super.nextToken();
                if (++count > MAX_TOKENS) throw new Stop(Problem.LIMIT, span(source, t, t), "Token count");
                return t;
            }
        };
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        Python3Parser parser = new Python3Parser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.addErrorListener(errors);
        parser.addParseListener(new org.antlr.v4.runtime.tree.ParseTreeListener() {
            public void visitTerminal(org.antlr.v4.runtime.tree.TerminalNode node) {}
            public void visitErrorNode(org.antlr.v4.runtime.tree.ErrorNode node) {}
            private int depth;

            @Override public void enterEveryRule(ParserRuleContext ctx) {
                if (++depth > MAX_DEPTH) {
                    Token t = ctx.getStart();
                    throw new Stop(Problem.LIMIT, span(source, t, t), "Syntax depth");
                }
            }

            @Override public void exitEveryRule(ParserRuleContext ctx) { depth--; }
        });
        try {
            var tree = parser.file_input();
            List<Node> nodes = new ArrayList<>();
            for (var stmt : tree.stmt()) nodes.add(project(source, stmt, 0));
            return new ParseResult(new Node(Kind.MODULE,
                new Span(source.id, 0, input.size(), 1, 0), nodes), List.of());
        } catch (Stop stop) {
            return new ParseResult(null, List.of(stop.diagnostic));
        } catch (StackOverflowError exhausted) {
            // ANTLR prediction can recurse outside listener callbacks.
            return limit(origin, "Parser stack");
        }
    }

    private static ParseResult limit(Span span, String reason) {
        return new ParseResult(null, List.of(new Diagnostic(Problem.LIMIT, span, reason)));
    }

    private static final class Stop extends RuntimeException {
        final Diagnostic diagnostic;

        Stop(Problem problem, Span span, String message) {
            diagnostic = new Diagnostic(problem, span, message);
        }
    }

    private static Span span(SourceDocument source, Token first, Token last) {
        return new Span(source.id, first.getStartIndex(), last.getStopIndex() + 1,
            first.getLine(), first.getCharPositionInLine());
    }

    // Keep only semantic children. Operators and binding names come from grammar tokens.
    private static Node project(SourceDocument source, ParserRuleContext ctx, int depth) {
        Span at = span(source, ctx.getStart(), ctx.getStop());
        if (depth > MAX_DEPTH) throw new Stop(Problem.LIMIT, at, "Projection depth");
        String rule = Python3Parser.ruleNames[ctx.getRuleIndex()];
        String first = ctx.getStart().getText();
        int count = ctx.getChildCount();
        List<Node> args = new ArrayList<>();
        if ("atom_expr".equals(rule)) {
            if (count > MAX_DEPTH) throw new Stop(Problem.LIMIT, at, "Trailer count");
            var atom = (Python3Parser.Atom_exprContext) ctx;
            Node base = project(source, atom.atom(), depth + 1);
            for (var trailer : atom.trailer()) {
                args.clear();
                args.add(base);
                Kind kind = CALL;
                String value = "";
                if (trailer.name() != null) {
                    kind = ATTRIBUTE;
                    value = trailer.name().getText();
                } else if (trailer.subscriptlist() != null) {
                    kind = INDEX;
                    args.add(project(source, trailer.subscriptlist(), depth + 1));
                } else if (trailer.arglist() != null) {
                    for (var arg : trailer.arglist().argument()) args.add(project(source, arg, depth + 1));
                }
                base = new Node(kind, span(source, atom.getStart(), trailer.getStop()), value, args);
            }
            return atom.AWAIT() == null ? base : new Node(UNSUPPORTED, at, "await", List.of(base));
        }
        if ("import_stmt".equals(rule)) {
            var imp = (Python3Parser.Import_stmtContext) ctx;
            if (imp.import_name() != null) {
                for (var item : imp.import_name().dotted_as_names().dotted_as_name()) {
                    String path = item.dotted_name().getText();
                    String local = item.name() == null ? item.dotted_name().name(0).getText() : item.name().getText();
                    Node bound=binding(source,item,local,item.name()==null ? local : path);
                    // Preserve the referenced path separately from Python's top-level binding.
                    args.add(new Node(BIND_IMPORT,bound.span,local,List.of(bound.child(0),
                        new Node(NAME,bound.span,path,List.of()))));
                }
            } else {
                var from = imp.import_from();
                if (from.import_as_names() == null || from.dotted_name() == null
                        || from.getChild(1) != from.dotted_name()) return new Node(UNSUPPORTED, at, "import", args);
                for (var item : from.import_as_names().import_as_name()) {
                    args.add(binding(source, item, item.name(item.name().size()-1).getText(),
                        from.dotted_name().getText()+"."+item.name(0).getText()));
                }
            }
            return new Node(IMPORT, at, ctx.getText(), args);
        }
        if ("typedargslist".equals(rule)) {
            for (int i = 0; i < count; i++) {
                if (ctx.getChild(i) instanceof Python3Parser.TfpdefContext) {
                    var param = (Python3Parser.TfpdefContext) ctx.getChild(i);
                    List<Node> parts = new ArrayList<>();
                    if (param.test() != null) parts.add(annotation(project(source, param.test(), depth+1)));
                    Token end = param.getStop();
                    if (i+2 < count && "=".equals(ctx.getChild(i+1).getText())) {
                        var def = (ParserRuleContext) ctx.getChild(i+=2);
                        parts.add(project(source, def, depth+1));
                        end = def.getStop();
                    }
                    args.add(new Node(PARAMETER, span(source,param.getStart(),end),param.name().getText(),parts));
                } else if (!",".equals(ctx.getChild(i).getText())) {
                    args.add(new Node(UNSUPPORTED, at, "variadic", List.of()));
                }
            }
            return new Node(BLOCK, at, "parameters", args);
        }

        boolean comma = false;
        for (int i = 0; i < count; i++) {
            if (ctx.getChild(i) instanceof ParserRuleContext) {
                args.add(project(source, (ParserRuleContext)ctx.getChild(i), depth+1));
            } else if (",".equals(ctx.getChild(i).getText())) comma = true;
        }
        switch (rule) {
            case "name": return new Node(NAME, at, ctx.getText(), args);
            case "simple_stmts": case "block": return new Node(BLOCK, at, args);
            case "simple_stmt": return new Node(STATEMENT, at, args);
            case "parameters": return args.isEmpty() ? new Node(BLOCK, at, args) : args.get(0);
            case "funcdef":
                if (args.size()==4) args.set(2, annotation(args.get(2)));
                return new Node(FUNCTION, at, args.get(0).value, args);
            case "classdef": return new Node(CLASS, at, args.get(0).value, args);
            case "return_stmt": return new Node(RETURN, at, args);
            case "if_stmt": return new Node(IF, at, args);
            case "while_stmt": return new Node(WHILE, at, args);
            case "for_stmt": return new Node(FOR, at, args);
            case "with_stmt": return new Node(WITH, at, args);
            case "with_item": return new Node(CONTEXT, at, args);
            case "pass_stmt": return new Node(BLOCK, at, args);
            case "annassign": return new Node(ANNOTATION, at, args);
            case "expr_stmt":
                if (count == 1) return args.get(0);
                if (args.get(1).kind == ANNOTATION) {
                    Node ann = args.get(1);
                    args.set(1, annotation(ann.child(0)));
                    if (ann.children.size()==2) args.add(ann.last());
                    return new Node(ASSIGN, at, ":", args);
                }
                return new Node(ASSIGN, at, ctx.getChild(1).getText(), args);
            case "argument":
                if (count==1) return new Node(ARGUMENT, at, args);
                if (count==3 && "=".equals(ctx.getChild(1).getText()))
                    return new Node(KEYWORD_ARGUMENT, at, args.get(0).value, args);
                break;
            case "dictorsetmaker":
                if (!args.isEmpty() && args.size()%2==0 && (count==args.size()*2-1 || count==args.size()*2)) {
                    for (int i=1;i<count;i+=2)
                        if (!ctx.getChild(i).getText().equals(i%4==1?":":","))
                            return new Node(UNSUPPORTED,at,rule,args);
                    return new Node(MAPPING,at,args);
                }
                break;
            case "atom":
                if ("{".equals(first) && args.size()==1 && args.get(0).kind==MAPPING) return args.get(0);
                if ("[".equals(first)) {
                    if (args.size()==1 && args.get(0).kind==TUPLE
                            && ctx.getChild(1).getChildCount()>1) args = args.get(0).children;
                    return new Node(LIST, at, args);
                }
                if ("(".equals(first) && args.isEmpty()) return new Node(TUPLE, at, args);
                if (count==1 && args.isEmpty()) return new Node(LITERAL, at, first, args);
                if (args.size()==1 && !"{".equals(first)) return args.get(0);
                break;
            case "testlist": case "testlist_comp": case "exprlist": case "testlist_star_expr":
                if (comma) return new Node(TUPLE, at, args);
                if (count==1) return args.get(0);
                break;
            case "comparison":
                if (count==3) return new Node(EXPRESSION,at,ctx.getChild(1).getText(),List.of(args.get(0),args.get(2)));
                if (count==1) return args.get(0);
                break;
            case "expr": case "not_test": case "and_test": case "or_test":
                if (count==1) return args.get(0);
                if (count==2 || count==3) return new Node(EXPRESSION, at, count==2 ? first : ctx.getChild(1).getText(), args);
                break;
            case "stmt": case "compound_stmt": case "flow_stmt": case "test":
            case "subscript_": case "subscriptlist":
                if (count==1 && args.size()==1) return args.get(0);
                break;
            default: break;
        }
        return new Node(UNSUPPORTED, at, rule, args);
    }

    private static Node annotation(Node expr) {
        return new Node(ANNOTATION, expr.span, List.of(expr));
    }

    private static Node binding(SourceDocument doc, ParserRuleContext item, String local, String path) {
        Span at = span(doc,item.getStart(),item.getStop());
        return new Node(BIND_IMPORT, at, local, List.of(new Node(NAME,at,path,List.of())));
    }
}
