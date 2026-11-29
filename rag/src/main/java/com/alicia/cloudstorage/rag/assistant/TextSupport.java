package com.alicia.cloudstorage.rag.assistant;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

final class TextSupport {

    static final String QUOTED_NODE_NAME =
            "“[^”]+”|\"[^\"]+\"|(?<![A-Za-z0-9_])'[^']+'(?![A-Za-z0-9_])|‘[^’]+’|《[^》]+》|「[^」]+」|『[^』]+』";
    static final String RENAME_VERB = "重命名|改名|换(?:个|一下)?(?:名字|名称|名)";
    private static final Pattern QUOTED_NODE_NAME_PATTERN = Pattern.compile(QUOTED_NODE_NAME);

    private TextSupport() {
    }

    static String normalizeText(String text) {
        return text == null ? "" : text.toUpperCase().replaceAll("\\s+", "");
    }

    static String normalizeSearchText(String text) {
        return (text == null ? "" : text)
                .toLowerCase()
                .replaceAll("[，。,.!?！？:：;；\"'“”‘’`()\\[\\]{}《》<>]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    static boolean containsAny(String text, List<String> keywords) {
        String normalized = normalizeText(text);
        return keywords.stream()
                .map(TextSupport::normalizeText)
                .filter(keyword -> !keyword.isBlank())
                .anyMatch(normalized::contains);
    }

    static List<List<String>> parseKeywordGroups(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split(";"))
                .map(TextSupport::parseKeywords)
                .filter(group -> !group.isEmpty())
                .toList();
    }

    static List<String> parseKeywords(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split("\\|"))
                .map(String::trim)
                .filter(keyword -> !keyword.isBlank())
                .toList();
    }

    static List<String> tokenize(String value) {
        String normalized = normalizeSearchText(value);
        if (normalized.isBlank()) {
            return List.of();
        }
        return Arrays.stream(normalized.split("[\\s/\\\\_-]+"))
                .map(String::trim)
                .filter(term -> !term.isBlank())
                .toList();
    }

    static String sanitizeNodeName(String value) {
        return value == null ? "" : value.trim()
                .replaceAll("^[\\s，。,.!?！？:：;；\"'“”‘’`()\\[\\]{}《》<>]+", "")
                .replaceAll("[\\s，。,.!?！？:：;；\"'“”‘’`()\\[\\]{}《》<>]+$", "");
    }

    static String unwrapNodeName(String value) {
        String name = value == null ? "" : value.strip();
        return QUOTED_NODE_NAME_PATTERN.matcher(name).matches()
                ? name.substring(1, name.length() - 1).strip()
                : name;
    }

    static boolean containsQuotedNodeName(String message, String name) {
        return message != null && !name.isBlank() && QUOTED_NODE_NAME_PATTERN.matcher(message).results()
                .anyMatch(token -> unwrapNodeName(token.group()).equals(name));
    }

    static String unwrapNodeNameFromMessage(String message, String value) {
        if (message == null || value.length() < 2 || !message.contains(value)) {
            return value;
        }
        // A value that is only present inside another quoted token may include literal quotes.
        var quoted = QUOTED_NODE_NAME_PATTERN.matcher(message);
        String resolved = null;
        boolean ambiguous = false;
        while (quoted.find()) {
            String token = quoted.group();
            String name = unwrapNodeName(token);
            if (value.equals(name)) {
                return value;
            }
            boolean truncatedAtWhitespace = token.length() > value.length() && token.startsWith(value)
                    && Character.isWhitespace(token.charAt(value.length()));
            if (value.equals(token) || truncatedAtWhitespace) {
                ambiguous |= resolved != null && !resolved.equals(name);
                resolved = name;
            }
        }
        if (resolved == null) {
            return value;
        }
        return ambiguous ? "" : resolved;
    }

    static String maskQuotedNodeNames(String value) {
        return QUOTED_NODE_NAME_PATTERN.matcher(value).replaceAll("“名称”");
    }

    static String maskQuotedNodeNamesPreservingOffsets(String value) {
        return QUOTED_NODE_NAME_PATTERN.matcher(value)
                .replaceAll(quoted -> "名".repeat(quoted.group().length()));
    }

    static boolean isInsideQuotedNodeName(String value, int offset) {
        var quoted = QUOTED_NODE_NAME_PATTERN.matcher(value);
        while (quoted.find() && quoted.start() < offset) {
            if (offset < quoted.end()) {
                return true;
            }
        }
        return false;
    }

    static String compactOutsideQuotedNames(String value) {
        var quoted = QUOTED_NODE_NAME_PATTERN.matcher(value);
        StringBuilder compact = new StringBuilder(value.length());
        int position = 0;
        while (quoted.find()) {
            compact.append(value.substring(position, quoted.start()).replaceAll("\\s+", ""));
            compact.append(quoted.group());
            position = quoted.end();
        }
        return compact.append(value.substring(position).replaceAll("\\s+", "")).toString();
    }

    static String extractExtension(String name) {
        if (name == null) {
            return "";
        }
        int index = name.lastIndexOf('.');
        return index >= 0 && index < name.length() - 1 ? name.substring(index + 1).toLowerCase() : "";
    }

    static String replaceTerms(String text, List<String> terms) {
        if (text == null || text.isBlank() || terms == null || terms.isEmpty()) {
            return text == null ? "" : text;
        }
        String pattern = terms.stream()
                .filter(term -> term != null && !term.isBlank())
                .sorted((left, right) -> Integer.compare(right.length(), left.length()))
                .map(Pattern::quote)
                .reduce((left, right) -> left + "|" + right)
                .orElse("");
        return pattern.isBlank() ? text : text.replaceAll("(?i)(" + pattern + ")", " ");
    }

    static String safeFormat(String template, java.util.Map<String, ?> values) {
        String result = template == null ? "" : template;
        for (MapEntry entry : values.entrySet().stream()
                .map(item -> new MapEntry(item.getKey(), item.getValue() == null ? "" : String.valueOf(item.getValue())))
                .toList()) {
            result = result.replace("{" + entry.key() + "}", entry.value());
        }
        return result;
    }

    private record MapEntry(String key, String value) {
    }
}
