package com.alicia.cloudstorage.rag.assistant;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A location stated outside a literal name constrains every read-only search plan. */
final class SearchScopeConstraint {
    private static final String TOKEN = "[^\\s，,。.!！?？；;“”‘’\"'《》「」『』]+?";
    private static final String RESTRICTION = "(?:范围)?(?:只|仅)(?:限(?:于|在)?|在)|(?:搜索|查询)?范围(?:为|是)";
    private static final Pattern PREFIX = Pattern.compile(
            "(?<negative>不要|不是|别|不)?(?:(?<restricted>" + RESTRICTION + ")|(?<![现正存所])在)\\s*");
    private static final String DESCRIPTOR = "(?:文件夹|目录)";
    private static final String LOCATIVE = "(?:里面|下面|里|内|下|中)";
    private static final String BOUNDARY = "(?=$|[\\s，,。.!！?？；;、]|或|和|以及|搜|查|找|检索|翻|看|列出|筛选|文件名|按)";
    private static final Pattern TARGET = Pattern.compile(
            "(?:(?<quoted>" + TextSupport.QUOTED_NODE_NAME + ")\\s*(?:" + DESCRIPTOR + ")?(?:" + LOCATIVE + ")?"
                    + "|(?<relative>整个云盘|全部云盘|全盘|云盘根目录|根目录|根文件夹|当前目录|当前文件夹|当前这一层)"
                    + "(?:" + LOCATIVE + ")?" + BOUNDARY
                    + "|(?<named>" + TOKEN + ")(?:" + DESCRIPTOR + "(?:" + LOCATIVE + ")?|" + LOCATIVE + ")" + BOUNDARY
                    + "|(?<path>/[^\\s，,。!！?？；;“”‘’\"'《》「」『』]+?)" + BOUNDARY + ")");
    private static final Pattern ALTERNATIVE = Pattern.compile("\\s*(?:或|和|以及|、)");
    private static final SemanticFrame.Scope UNRESOLVED = new SemanticFrame.Scope("NAMED_FOLDER", "", "");

    private SearchScopeConstraint() {
    }

    static Optional<SemanticFrame.Scope> read(String message) {
        if (message == null || message.isBlank()) {
            return Optional.empty();
        }
        String masked = TextSupport.maskQuotedNodeNamesPreservingOffsets(message);
        Matcher prefix = PREFIX.matcher(masked);
        Matcher target = TARGET.matcher(message);
        SemanticFrame.Scope scope = null;
        while (prefix.find()) {
            target.region(prefix.end(), message.length());
            if (!target.lookingAt()) {
                if (prefix.group("restricted") != null) {
                    return Optional.of(UNRESOLVED);
                }
                continue;
            }
            if (prefix.group("negative") != null || ALTERNATIVE.matcher(message).region(target.end(), message.length()).lookingAt()) {
                return Optional.of(UNRESOLVED);
            }
            SemanticFrame.Scope next = scope(target);
            if (scope != null && !scope.equals(next)) {
                return Optional.of(UNRESOLVED);
            }
            scope = next;
            prefix.region(target.end(), message.length());
        }
        return Optional.ofNullable(scope);
    }

    private static SemanticFrame.Scope scope(Matcher match) {
        if (match.group("relative") != null) {
            String relative = match.group("relative");
            String type = relative.startsWith("当前") ? "CURRENT" : relative.contains("根") ? "ROOT" : "ALL";
            return new SemanticFrame.Scope(type, "", "");
        }
        String name = match.group("named");
        if (match.group("quoted") != null) {
            name = TextSupport.unwrapNodeName(match.group("quoted"));
        } else if (name == null) {
            name = match.group("path");
        }
        return new SemanticFrame.Scope("NAMED_FOLDER", name, name.toLowerCase(Locale.ROOT).replaceAll("\\s+", ""));
    }
}
