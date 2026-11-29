package com.alicia.cloudstorage.rag.assistant;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses operation arguments into stable source and destination roles. */
final class OperationArgumentResolver {

    static final String LITERAL_MOVE_DESTINATION = "target_folder_literal";

    private static final Set<String> SUPPORTED_OPERATIONS = Set.of(
            "SHARE", "DELETE", "MOVE", "RENAME", "UPLOAD"
    );
    private static final Set<String> GENERIC_FILES = Set.of(
            "文件", "文档", "资料", "图片", "照片", "相片", "截图", "视频", "视屏", "影片", "音频", "音乐", "压缩包", "压缩文件"
    );
    private static final Set<String> GENERIC_FOLDERS = Set.of("文件夹", "目录");
    private static final Set<String> GENERIC_ANY = Set.of(
            "内容", "东西", "文件和文件夹", "文件与文件夹", "文件及文件夹", "文件、文件夹"
    );
    private static final Pattern EXPLICIT_NAME_PREFIX = Pattern.compile(
            "^(?:(?:文件|文件夹|目录)?(?:名|名称|文件名)为|叫做|叫)(.+)$"
    );
    private static final String QUOTED_TYPED_NAME =
            "(" + TextSupport.QUOTED_NODE_NAME + ")(?:的)?(文件夹|目录|文件)?";
    private static final Pattern QUOTED_NAME = Pattern.compile("^" + QUOTED_TYPED_NAME + "$");
    private static final Pattern QUOTED_MOVE_SOURCE_WITH_INTENTION =
            Pattern.compile("^(" + QUOTED_TYPED_NAME + ")(?:想要|想|要)$");
    private static final Pattern ROOT_SCOPE = Pattern.compile(
            "^(云盘根目录|根目录|根文件夹|我的云盘|顶层目录|最外层)(?:下|中|里|内)?(?:的)?(.*)$"
    );
    private static final Pattern CURRENT_SCOPE = Pattern.compile(
            "^(当前目录|当前文件夹)(?:下|中|里|内)?(?:的)?(.*)$"
    );
    private static final Pattern NAMED_SCOPE = Pattern.compile(
            "^(.+?(?:目录|文件夹))(?:下|中|里|内|的)(?:的)?(.+)$"
    );
    private static final Pattern LEADING_ALL = Pattern.compile(
            "^(?:(?:所有|全部|全都)(?:的)?|散着的|散落(?:着)?的|同类型(?:的)?|批量|统一)"
    );
    private static final Pattern TRAILING_ALL = Pattern.compile("(?:都|全部|全都|全|统一)$");
    private static final Pattern LEADING_SINGLE = Pattern.compile("^(?:一个|某个|任意一个|任意|一(?:张|份|段|部|首|篇))");
    private static final Pattern EXTENSION_COLLECTION = Pattern.compile(
            "^\\.?[A-Za-z0-9]{1,16}(?:格式)?(?:的)?(?:文件|文档|资料)$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern REFERENCE = Pattern.compile(
            "^(?:它|它们|这个|那个|这些|那些|这个文件|那个文件|这个文件夹|那个文件夹|"
                    + "刚才那个|刚才的文件|刚才的文件夹|第[一二三四五六七八九十0-9]+个(?:文件|文件夹)?|"
                    + "另一个(?:文件|文件夹)?|剩下的(?:文件|文件夹)?)$"
    );
    private static final Pattern MOVE_SPLIT = Pattern.compile(
            "^(.*?)"
                    + "(?:移动到|移到|挪到|转移到|搬到|归档到|放到|移动至|移至|挪至|转移至|搬至|归档至|放进)"
                    + "(.+)$"
    );
    private static final Pattern ENGLISH_MOVE_SPLIT = Pattern.compile(
            "^(?:please\\s+)?move\\s+(.+?)\\s+to\\s+(.+?)\\s*\\.?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern MOVE_LEADING_SPLIT = Pattern.compile(
            "^(?:移动|搬|挪)(?:一下)?(.+?)(?:到|至|进)(.+)$"
    );
    private static final Pattern MOVE_COMMAND_PREFIX = Pattern.compile(
            "^(?:(?:请|麻烦|帮我)\\s*)*(?:那\\s*)?(?:先\\s*)?(?:(?:只|仅)\\s*(?:把\\s*)?)?"
    );
    private static final Pattern REJECTED_RENAME_PREFIX = Pattern.compile(
            "^(?:(?:请|先|暂时)\\s*)?(?:不要|别|不用|不必|无需)\\s*(?:"
                    + TextSupport.RENAME_VERB + ")(?:了)?\\s*[，,；;]\\s*(?=(?:只|仅)(?:把|将))"
    );
    private static final String FOLDER_NAME_MARKER =
            "(?:(?:名字|名称|名)(?:叫做|叫|定为|用|为|是)|命名为|取名为|叫做|叫|名为)";
    private static final String FOLDER_CREATION_START =
            "^(?:(?:请|麻烦|帮我|给我|就|先)\\s*)*"
                    + "(?:(?:在|到)(当前目录|当前文件夹|当前这一层|这一层|当前层|本层|云盘根目录|根目录|这里)(?:下|中|里|内)?\\s*)?"
                    + "(?:再|先|另)?(?:创建|新建|建立|建)(?:一个|1个|个)?\\s*";
    private static final Pattern UNNAMED_SUBDIRECTORY = Pattern.compile(FOLDER_CREATION_START + "子(?:目录|文件夹)$");
    private static final Pattern QUOTED_FOLDER_CREATION = Pattern.compile(
            FOLDER_CREATION_START
                    + "(?:(?:文件夹|目录)\\s*[，,]?\\s*" + FOLDER_NAME_MARKER + "\\s*("
                    + TextSupport.QUOTED_NODE_NAME + ")|" + FOLDER_NAME_MARKER + "\\s*("
                    + TextSupport.QUOTED_NODE_NAME + ")(?:的)?(?:文件夹|目录))$"
    );
    private static final Pattern MOVE_DESTINATION_REPLY = Pattern.compile(
            "(?:(?:目的地|目标(?:目录|文件夹)?)(?:改成|改为|换成|是|为)|"
                    + "^(?:移动到|移到|挪到|搬到|放到|放进|到|至|进))\\s*(.+)$"
    );
    private static final Pattern DESTINATION_CHOICE = Pattern.compile(
            "[^，,。；;!?！？]+?(?:[，,]?\\s*)(?:或者|还是|或是|或(?![者是])|(?<![a-z0-9_])or(?![a-z0-9_]))"
                    + "\\s*[^，,。；;!?！？\\s]",
            Pattern.CASE_INSENSITIVE
    );
    private static final String RENAME_SEPARATOR = "(?:重命名为|重命名成|改名为|改名成|改成|改为)";
    private static final Pattern RENAME_SPLIT = Pattern.compile("^(.*?)" + RENAME_SEPARATOR + "(.+)$");
    private static final Pattern QUOTED_RENAME = Pattern.compile(
            "^(?:请|麻烦|帮我|给我|先)*(?:把|将)?(?<source>" + QUOTED_TYPED_NAME + ")"
                    + RENAME_SEPARATOR + "(?<newName>" + TextSupport.QUOTED_NODE_NAME + ")\\.?$"
    );
    private static final Pattern QUOTED_RENAME_SOURCE = Pattern.compile(
            "^(?:请|麻烦|帮我|给我|我想|我要|我打算|我准备|先|想|要|打算|准备)*(?:给|为|把|将)?"
                    + "(?<source>" + QUOTED_TYPED_NAME + ")(?:想|要|需要|打算)?(?:"
                    + TextSupport.RENAME_VERB + ")(?=$|[，,。；;])"
    );
    private static final String OPERATION_NAME = "(?:新)?(?:文件名|文件夹名|目录名|名字|名称)";
    private static final String LATER = "(?:下一(?:条|句|轮)|稍后|回头|待会儿?|等下|等会儿?|一会儿?|晚点|之后)";
    private static final Pattern DEFERRED_OPERATION_NAME = Pattern.compile(
            "(?:^|[，,。；;])\\s*(?:" + OPERATION_NAME + "\\s*(?:我)?"
                    + "(?:还(?:没|未)(?:说|给|想好|定)|尚未(?:说|给|确定)|待定|"
                    + LATER + "(?:再)?(?:说|发|给(?:你)?|补充?|告诉你))|"
                    + "(?:我)?" + LATER + "(?:再)?(?:补充?|说|发|给|告诉你)" + OPERATION_NAME + ")"
                    + "(?=$|[\\s，,。；;！!？?]|吧)"
    );
    private static final Pattern RENAME_INSTEAD_OF_DELETE = Pattern.compile(
            "^(?:(?:请|先)\\s*)?(?:不要|别|不用|不必)(?:删除|删掉|移除)\\s*("
                    + TextSupport.QUOTED_NODE_NAME + ")\\s*[，,；;]\\s*"
                    + "(?:只|仅|而是|改为)(?:把|将)(?:它|该文件|这个文件)\\s*"
                    + RENAME_SEPARATOR + "\\s*("
                    + TextSupport.QUOTED_NODE_NAME + ")$"
    );
    private static final Pattern RENAME_COLLOQUIAL_SPLIT = Pattern.compile(
            "^(?:那个|这个)?[《“\"]([^》”\"]+)[》”\"](?:给我)?"
                    + "(?:改个名(?:儿|字)?|换个名(?:儿|字)?)[，,]?(?:叫做|叫)(.+)$"
    );
    private static final Pattern RENAME_TARGET_ONLY = Pattern.compile("^(?:重命名|改名)(.+)$");
    private static final Pattern UPLOAD_SPLIT = Pattern.compile(
            "^(.*?)(?:上传到|上传至|传到|传进|放到)(.+)$"
    );
    private static final Pattern UPLOAD_LEADING_SPLIT = Pattern.compile("^(?:上传|导入)(.+?)(?:到|至|进)(.+)$");
    private static final String UPLOAD_INPUT = "(?:附件|本地文件夹|本地文件|文件)";
    private static final String UPLOAD_INPUT_STATUS =
            "(?:我)?(?:(?:还没|还未|尚未|没有|没)|(?:下一(?:条|句|轮)|稍后|待会儿?|一会儿?|晚点)(?:再)?)"
                    + "(?:选择|选|挑选|挑|提供)(?:好|定|完)?";
    private static final Pattern QUOTED_UPLOAD_DESTINATION_WITH_INPUT_NOTE = Pattern.compile(
            "^(" + QUOTED_TYPED_NAME + "(?:中|里|下|内)?)[，,。；;]"
                    + "(?:" + UPLOAD_INPUT + UPLOAD_INPUT_STATUS + "|" + UPLOAD_INPUT_STATUS + UPLOAD_INPUT + ")$"
    );

    Optional<Resolution> resolve(String message, String operation) {
        String normalizedOperation = operation == null ? "" : operation.trim().toUpperCase(Locale.ROOT);
        String text = normalize(message);
        if (!SUPPORTED_OPERATIONS.contains(normalizedOperation) || text.isBlank()) {
            return Optional.empty();
        }
        if (!"SHARE".equals(normalizedOperation) && NamePredicateParser.parse(text).isPresent()) {
            return Optional.empty();
        }

        return switch (normalizedOperation) {
            case "SHARE" -> parseSingleSource(text, normalizedOperation, this::shareSource);
            case "DELETE" -> parseSingleSource(text, normalizedOperation, this::deleteSource);
            case "MOVE" -> parseMove(moveArgumentsFor(message));
            case "RENAME" -> renameInsteadOfDelete(message).or(() -> quotedRename(message))
                    .or(() -> deferredQuotedRename(message)).or(() -> parseRename(text));
            case "UPLOAD" -> parseUpload(text);
            default -> Optional.empty();
        };
    }

    Optional<FolderCreation> quotedFolderCreation(String message) {
        Matcher command = QUOTED_FOLDER_CREATION.matcher(normalize(message));
        if (!command.matches()) {
            return Optional.empty();
        }
        String name = TextSupport.unwrapNodeName(command.group(2) == null ? command.group(3) : command.group(2));
        String parent = command.group(1) != null && rootAlias(command.group(1)) ? "根目录" : "当前目录";
        return name.isBlank() ? Optional.empty() : Optional.of(new FolderCreation(parent, name));
    }

    boolean isUnnamedSubdirectory(String message) {
        return UNNAMED_SUBDIRECTORY.matcher(normalize(message)).matches();
    }

    Optional<Resolution> directQuotedMove(String message) {
        return parseMove(moveArgumentsFor(message)).filter(move ->
                move.source().nameKind() == NameKind.EXPLICIT && move.destination().literal()
                        && !move.needsClarification());
    }

    Optional<Resolution> renameInsteadOfDelete(String message) {
        Matcher explicit = RENAME_INSTEAD_OF_DELETE.matcher(normalizePreservingSpaces(message));
        if (!explicit.matches()) {
            return Optional.empty();
        }
        String sourceName = TextSupport.unwrapNodeName(explicit.group(1));
        String newName = TextSupport.unwrapNodeName(explicit.group(2));
        if (sourceName.isBlank() || newName.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(resolution("RENAME",
                new NodeSelector(sourceName, NameKind.EXPLICIT, inferResultType(sourceName), "", "ALL", "", Quantifier.SINGLE),
                Destination.empty(), newName, false));
    }

    Optional<Resolution> quotedRename(String message) {
        Matcher command = QUOTED_RENAME.matcher(normalize(message));
        if (!command.matches()) {
            return Optional.empty();
        }
        NodeSelector source = parseNodeSelector(command.group("source"));
        String newName = TextSupport.unwrapNodeName(command.group("newName"));
        return source.name().isBlank() || newName.isBlank() ? Optional.empty()
                : Optional.of(resolution("RENAME", source, Destination.empty(), newName, false));
    }

    Optional<Resolution> deferredQuotedRename(String message) {
        String text = normalize(message);
        Matcher command = QUOTED_RENAME_SOURCE.matcher(text);
        if (!command.find() || (command.end() != text.length() && !defersOperationName(text.substring(command.end())))) {
            return Optional.empty();
        }
        NodeSelector source = parseNodeSelector(command.group("source"));
        return source.name().isBlank() ? Optional.empty()
                : Optional.of(resolution("RENAME", source, Destination.empty(), "", false));
    }

    static boolean defersOperationName(String message) {
        return DEFERRED_OPERATION_NAME.matcher(TextSupport.maskQuotedNodeNames(message)).find();
    }

    boolean hasConflictingMoveDestinations(String message, boolean moveContext, boolean awaitingDestination) {
        // Keep quoted names visible as arguments without interpreting their contents as command syntax.
        String structural = TextSupport.maskQuotedNodeNames(normalizePreservingSpaces(message));
        if (moveArgumentsFor(message).map(MoveArguments::destination).map(TextSupport::maskQuotedNodeNames)
                .filter(this::hasDestinationChoice).isPresent()) {
            return true;
        }
        if (!moveContext) {
            return false;
        }
        Matcher reply = MOVE_DESTINATION_REPLY.matcher(structural);
        return reply.find() ? hasDestinationChoice(reply.group(1))
                : awaitingDestination && hasDestinationChoice(structural);
    }

    Optional<NodeSelector> literalMoveSource(String message) {
        return moveArgumentsFor(message).flatMap(arguments -> {
            NodeSelector source = parseNodeSelector(arguments.source());
            String name = source.name();
            boolean simpleFileName = name.matches("[^\\s，,。；;!?！？<>《》“”「」『』]+\\.[A-Za-z0-9]{1,16}");
            if (source.nameKind() != NameKind.EXPLICIT && !simpleFileName) {
                return Optional.empty();
            }
            return Optional.of(new NodeSelector(
                    name, NameKind.EXPLICIT, inferResultType(name), "", "ALL", "", Quantifier.SINGLE));
        });
    }

    private boolean hasDestinationChoice(String destination) {
        return DESTINATION_CHOICE.matcher(destination.strip()).lookingAt();
    }

    private Optional<Resolution> parseSingleSource(
            String text,
            String operation,
            SourceExtractor extractor
    ) {
        String sourceSurface = extractor.extract(text);
        if (sourceSurface.isBlank()) {
            return Optional.empty();
        }
        NodeSelector source = parseNodeSelector(sourceSurface);
        return Optional.of(resolution(operation, source, Destination.empty(), "", false));
    }

    private Optional<Resolution> parseMove(Optional<MoveArguments> arguments) {
        if (arguments.isEmpty()) {
            return Optional.empty();
        }
        MoveArguments parsed = arguments.get();
        Destination destination = destination(parsed.destination());
        if (parsed.source().isBlank() || destination.surface().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(resolution(
                "MOVE",
                parseNodeSelector(parsed.source()),
                destination,
                "",
                false
        ));
    }

    private Optional<MoveArguments> moveArgumentsFor(String message) {
        String raw = normalizePreservingSpaces(message);
        Matcher english = ENGLISH_MOVE_SPLIT.matcher(TextSupport.maskQuotedNodeNamesPreservingOffsets(raw));
        if (english.matches()) {
            return Optional.of(moveArguments(raw, english));
        }
        String command = MOVE_COMMAND_PREFIX.matcher(REJECTED_RENAME_PREFIX.matcher(normalize(raw)).replaceFirst(""))
                .replaceFirst("");
        String structure = TextSupport.maskQuotedNodeNamesPreservingOffsets(command);
        Matcher matcher = MOVE_SPLIT.matcher(structure);
        if (matcher.matches()) {
            return Optional.of(moveArguments(command, matcher));
        }
        Matcher leading = MOVE_LEADING_SPLIT.matcher(structure);
        return leading.matches() ? Optional.of(moveArguments(command, leading)) : Optional.empty();
    }

    private MoveArguments moveArguments(String text, Matcher structure) {
        String source = stripObjectPrefix(text.substring(structure.start(1), structure.end(1)));
        Matcher quotedSource = QUOTED_MOVE_SOURCE_WITH_INTENTION.matcher(source);
        if (quotedSource.matches()) {
            source = quotedSource.group(1);
        }
        return new MoveArguments(source, text.substring(structure.start(2), structure.end(2)));
    }

    private Optional<Resolution> parseRename(String text) {
        String value = stripCourtesy(text);
        Matcher colloquial = RENAME_COLLOQUIAL_SPLIT.matcher(value);
        if (colloquial.matches()) {
            String sourceName = cleanName(colloquial.group(1));
            String newName = cleanName(colloquial.group(2));
            if (sourceName.isBlank() || newName.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(resolution(
                    "RENAME",
                    parseNodeSelector(sourceName),
                    Destination.empty(),
                    newName,
                    false
            ));
        }
        Matcher matcher = RENAME_SPLIT.matcher(TextSupport.maskQuotedNodeNamesPreservingOffsets(value));
        if (matcher.matches()) {
            String sourceSurface = normalizeBatchRenameSource(stripObjectPrefix(value.substring(0, matcher.end(1))));
            String newName = cleanName(value.substring(matcher.start(2)));
            if (sourceSurface.isBlank() || newName.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(resolution(
                    "RENAME",
                    parseNodeSelector(sourceSurface),
                    Destination.empty(),
                    newName,
                    false
            ));
        }
        Matcher targetOnly = RENAME_TARGET_ONLY.matcher(value);
        if (!targetOnly.matches()) {
            return Optional.empty();
        }
        String sourceSurface = stripObjectPrefix(targetOnly.group(1));
        if (sourceSurface.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(resolution(
                "RENAME",
                parseNodeSelector(sourceSurface),
                Destination.empty(),
                "",
                false
        ));
    }

    private Optional<Resolution> parseUpload(String text) {
        String value = stripCourtesy(text);
        Matcher matcher = UPLOAD_SPLIT.matcher(value);
        if (!matcher.matches()) {
            matcher = UPLOAD_LEADING_SPLIT.matcher(value);
            if (!matcher.matches()) {
                return Optional.empty();
            }
        }
        String sourceSurface = stripObjectPrefix(matcher.group(1));
        String destinationSurface = cleanDestination(matcher.group(2));
        if (destinationSurface.isBlank()) {
            return Optional.empty();
        }
        Matcher inputNote = QUOTED_UPLOAD_DESTINATION_WITH_INPUT_NOTE.matcher(destinationSurface);
        if (inputNote.matches()) {
            destinationSurface = inputNote.group(1);
        }

        boolean cloudSource = false;
        if (!sourceSurface.isBlank() && !isClientInputReference(sourceSurface)) {
            NodeSelector possibleCloudSource = parseNodeSelector(sourceSurface);
            cloudSource = possibleCloudSource.nameKind() == NameKind.LEXICAL
                    || !"ALL".equals(possibleCloudSource.scopeType());
        }
        return Optional.of(resolution(
                "UPLOAD",
                NodeSelector.empty(),
                destination(destinationSurface),
                "",
                cloudSource
        ));
    }

    private Resolution resolution(
            String operation,
            NodeSelector source,
            Destination destination,
            String newName,
            boolean cloudUploadSource
    ) {
        if (cloudUploadSource) {
            return new Resolution(
                    operation,
                    source,
                    destination,
                    newName,
                    "upload_source_must_be_client_input",
                    "上传内容需要由手机本地文件选择器提供。请先选择本地文件或文件夹，再告诉我上传到哪个云盘目录。",
                    List.of("选择本地文件并上传到根目录", "选择本地文件夹并上传到项目资料")
            );
        }
        if (source.quantifier() == Quantifier.EXPLICIT_ALL && "SHARE".equals(operation)) {
            return new Resolution(
                    operation,
                    source,
                    destination,
                    newName,
                    "batch_share_unsupported",
                    "目前一次只能分享一个真实文件或文件夹。请告诉我要分享的单个名称，或先从候选中选择一个。",
                    List.of("分享合同.pdf", "分享第一个文件")
            );
        }
        if (source.quantifier() == Quantifier.EXPLICIT_ALL && "RENAME".equals(operation)) {
            return new Resolution(
                    operation,
                    source,
                    destination,
                    newName,
                    "batch_rename_strategy_unsupported",
                    "当前批量重命名只支持按名称条件统一添加前缀，不能把一组文件自由改成同一个名称。",
                    List.of("给名称带测试的文件统一添加前缀“归档-”", "把合同.pdf重命名为归档合同.pdf")
            );
        }
        if (List.of("SHARE", "DELETE", "MOVE", "RENAME").contains(operation)
                && source.nameKind() == NameKind.GENERIC) {
            return missingSource(operation, source, destination, newName);
        }
        if ("RENAME".equals(operation) && newName.isBlank()) {
            return new Resolution(
                    operation,
                    source,
                    destination,
                    "",
                    "new_name_required",
                    "已经确定要重命名的对象，请再告诉我新名称。",
                    List.of("改成最终报告.pdf", "重命名为归档合同.pdf")
            );
        }
        return new Resolution(
                operation,
                source,
                destination,
                newName,
                "",
                "",
                List.of()
        );
    }

    private Resolution missingSource(
            String operation,
            NodeSelector source,
            Destination destination,
            String newName
    ) {
        String question = switch (operation) {
            case "SHARE" -> "请告诉我要分享的单个文件或文件夹名称，例如“分享合同.pdf”。";
            case "DELETE" -> "请告诉我要删除的单个文件或文件夹名称；如需批量删除，请明确目录范围和“所有”对象。";
            case "MOVE" -> "请告诉我要移动的单个文件或文件夹名称；目标目录“" + destination.surface() + "”已保留。";
            case "RENAME" -> "请告诉我要重命名的单个文件或文件夹名称；新名称“" + newName + "”已保留。";
            default -> "请补充要处理的单个文件或文件夹名称。";
        };
        return new Resolution(
                operation,
                source,
                destination,
                newName,
                "source_target_required",
                question,
                switch (operation) {
                    case "MOVE" -> List.of("把合同.pdf移动到" + destination.surface());
                    case "RENAME" -> List.of("把合同.pdf重命名为" + newName);
                    case "DELETE" -> List.of("删除合同.pdf", "删除测试目录下的所有文件");
                    default -> List.of("分享合同.pdf", "分享第一个文件");
                }
        );
    }

    private NodeSelector parseNodeSelector(String rawSurface) {
        String surface = cleanSourceSurface(rawSurface)
                .replaceFirst("[，,](?:都)?(?:给我)?$", "");
        if (REFERENCE.matcher(surface).matches()) {
            return new NodeSelector("", NameKind.REFERENCE, "ANY", "", "ALL", "", Quantifier.UNSPECIFIED);
        }

        ExplicitName explicitName = explicitName(surface);
        if (explicitName != null) {
            return new NodeSelector(
                    explicitName.name(),
                    NameKind.EXPLICIT,
                    explicitName.resultType(),
                    "",
                    "ALL",
                    "",
                    Quantifier.SINGLE
            );
        }

        surface = surface.replaceFirst("^(.+?)(?:这个|那个|该)(?:文件夹|目录|文件)$", "$1");
        ScopedSurface scoped = scopedSurface(surface);
        QuantifiedSurface quantified = quantifiedSurface(scoped.objectSurface());
        String objectSurface = quantified.surface();
        boolean explicitAll = quantified.explicitAll();

        String genericType = genericResultType(objectSurface);
        if (explicitAll && EXTENSION_COLLECTION.matcher(objectSurface).matches()) {
            return new NodeSelector(
                    "",
                    NameKind.GENERIC,
                    "FILE",
                    "",
                    scoped.scopeType(),
                    scoped.folderSurface(),
                    Quantifier.EXPLICIT_ALL
            );
        }
        if (!genericType.isBlank() || objectSurface.isBlank()) {
            String resultType = genericType.isBlank() ? "ANY" : genericType;
            boolean explicitSingle = LEADING_SINGLE.matcher(objectSurface).find();
            Quantifier quantifier = explicitAll
                    ? Quantifier.EXPLICIT_ALL
                    : explicitSingle ? Quantifier.SINGLE
                    : scoped.scoped() ? Quantifier.IMPLICIT_SET : Quantifier.UNSPECIFIED;
            return new NodeSelector(
                    "",
                    NameKind.GENERIC,
                    resultType,
                    StorageFileCategory.normalizeSelector(objectSurface),
                    scoped.scopeType(),
                    scoped.folderSurface(),
                    quantifier
            );
        }

        String lexicalName = cleanName(objectSurface);
        if (lexicalName.endsWith("文件夹") && lexicalName.length() > "文件夹".length()) {
            lexicalName = lexicalName.substring(0, lexicalName.length() - "文件夹".length());
        }
        return new NodeSelector(
                lexicalName,
                NameKind.LEXICAL,
                inferResultType(objectSurface),
                "",
                scoped.scopeType(),
                scoped.folderSurface(),
                Quantifier.SINGLE
        );
    }

    private String normalizeBatchRenameSource(String sourceSurface) {
        if (sourceSurface.matches("^(?:所有|全部|全都|批量).+统一$")) {
            return sourceSurface.substring(0, sourceSurface.length() - "统一".length());
        }
        return sourceSurface;
    }

    private ExplicitName explicitName(String surface) {
        Matcher quoted = QUOTED_NAME.matcher(surface);
        if (quoted.matches()) {
            String name = TextSupport.unwrapNodeName(quoted.group(1));
            return name.isBlank() ? null : new ExplicitName(name, inferResultType(
                    quoted.group(2) == null ? name : quoted.group(2)));
        }
        Matcher marker = EXPLICIT_NAME_PREFIX.matcher(surface);
        if (!marker.matches()) {
            return null;
        }
        String remainder = marker.group(1);
        String classifier = "";
        Matcher classified = Pattern.compile("^(.+?)的(文件夹|目录|文件)$").matcher(remainder);
        if (classified.matches()) {
            remainder = classified.group(1);
            classifier = classified.group(2);
        }
        String name = cleanName(remainder);
        return name.isBlank()
                ? null
                : new ExplicitName(name, classifier.isBlank() ? inferResultType(name) : inferResultType(classifier));
    }

    private ScopedSurface scopedSurface(String surface) {
        Matcher root = ROOT_SCOPE.matcher(surface);
        if (root.matches() && hasScopeEvidence(surface, root.group(1))) {
            return new ScopedSurface("ROOT", root.group(1), root.group(2), true);
        }
        Matcher current = CURRENT_SCOPE.matcher(surface);
        if (current.matches() && hasScopeEvidence(surface, current.group(1))) {
            return new ScopedSurface("CURRENT", current.group(1), current.group(2), true);
        }
        Matcher named = NAMED_SCOPE.matcher(surface);
        if (named.matches()) {
            return new ScopedSurface("NAMED_FOLDER", named.group(1), named.group(2), true);
        }
        return new ScopedSurface("ALL", "", surface, false);
    }

    private boolean hasScopeEvidence(String surface, String alias) {
        String suffix = surface.substring(Math.min(alias.length(), surface.length()));
        QuantifiedSurface quantified = quantifiedSurface(suffix);
        return suffix.isBlank()
                || suffix.matches("^(?:下|中|里|内)(?:的)?.*")
                || suffix.startsWith("的")
                || !genericResultType(suffix).isBlank()
                || quantified.explicitAll();
    }

    private QuantifiedSurface quantifiedSurface(String rawSurface) {
        String surface = rawSurface == null ? "" : rawSurface.replaceFirst("^的", "");
        String candidate = surface;
        boolean explicitAll = false;
        Matcher leading = LEADING_ALL.matcher(candidate);
        if (leading.find()) {
            candidate = candidate.substring(leading.end());
            explicitAll = true;
        }
        Matcher trailing = TRAILING_ALL.matcher(candidate);
        if (trailing.find()) {
            candidate = candidate.substring(0, trailing.start());
            explicitAll = true;
        }
        if (explicitAll && (!genericResultType(candidate).isBlank()
                || EXTENSION_COLLECTION.matcher(candidate).matches())) {
            return new QuantifiedSurface(candidate, true);
        }
        return new QuantifiedSurface(surface, false);
    }

    private Destination destination(String rawSurface) {
        String surface = cleanDestination(rawSurface);
        Matcher quoted = QUOTED_NAME.matcher(surface);
        if (quoted.matches()) {
            return new Destination("NAMED_FOLDER", TextSupport.unwrapNodeName(quoted.group(1)), true);
        }
        String scopeType = rootAlias(surface)
                ? "ROOT"
                : currentAlias(surface) ? "CURRENT" : "NAMED_FOLDER";
        return new Destination(scopeType, surface, false);
    }

    private String shareSource(String text) {
        String value = stripCourtesy(text);
        Matcher leading = Pattern.compile("^(?:分享|共享)(?:一下)?(.+)$").matcher(value);
        if (leading.matches()) {
            return stripObjectPrefix(leading.group(1));
        }
        Matcher generatedForMe = Pattern.compile("^给我(?:生成|创建)(?:一个)?(.+?)(?:的)?分享链接$").matcher(value);
        if (generatedForMe.matches()) {
            return stripObjectPrefix(generatedForMe.group(1));
        }
        Matcher generatedForTarget = Pattern.compile("^给(.+?)(?:生成|创建)(?:一个)?分享链接$").matcher(value);
        if (generatedForTarget.matches()) {
            return stripObjectPrefix(generatedForTarget.group(1));
        }
        Matcher oneLink = Pattern.compile("^给我一个(.+?)(?:的)?分享链接$").matcher(value);
        if (oneLink.matches()) {
            return stripObjectPrefix(oneLink.group(1));
        }
        Matcher makeShareable = Pattern.compile("^(?:把|将)?(.+?)做成(?:可)?分享链接$").matcher(value);
        if (makeShareable.matches()) {
            return stripObjectPrefix(makeShareable.group(1));
        }
        Matcher send = Pattern.compile("^(?:把|将)?(.+?)(?:分享|共享|发)给我$").matcher(value);
        if (send.matches()) {
            return stripObjectPrefix(send.group(1));
        }
        Matcher namedLink = Pattern.compile("^给(名为.+?的(?:文件|文件夹|目录))(?:建个|创建)(?:分享|共享)?链接$").matcher(value);
        if (namedLink.matches()) {
            return stripObjectPrefix(namedLink.group(1));
        }
        Matcher link = Pattern.compile("^(?:生成|创建)(.+?)(?:的)?(?:分享|共享)链接$").matcher(value);
        if (link.matches()) {
            return stripObjectPrefix(link.group(1));
        }
        Matcher simpleLink = Pattern.compile("^创建(.+?)(?:分享|共享)?链接$").matcher(value);
        if (simpleLink.matches()) {
            return stripObjectPrefix(simpleLink.group(1));
        }
        Matcher possessiveLink = Pattern.compile("^(.+?)的(?:分享|共享)链接$").matcher(value);
        if (possessiveLink.matches()) {
            return stripObjectPrefix(possessiveLink.group(1));
        }
        Matcher trailing = Pattern.compile("^(?:把|将)?(.+?)(?:进行)?(?:分享|共享)(?:一下)?$").matcher(value);
        return trailing.matches() ? stripObjectPrefix(trailing.group(1)) : "";
    }

    private String deleteSource(String text) {
        String value = stripCourtesy(text);
        Matcher leading = Pattern.compile("^(?:删除|删掉|删了|删除掉|移除|清理掉)(.+)$").matcher(value);
        if (leading.matches()) {
            return stripObjectPrefix(leading.group(1));
        }
        Matcher recycleBin = Pattern.compile("^(?:把|将)?(.+?)(?:扔到|扔进|移入|放进)回收站$").matcher(value);
        if (recycleBin.matches()) {
            return stripObjectPrefix(recycleBin.group(1));
        }
        Matcher trailing = Pattern.compile("^(?:把|将)?(.+?)(?:删除|删掉|删了|删除掉|移除|清理掉)$").matcher(value);
        return trailing.matches() ? stripObjectPrefix(trailing.group(1)) : "";
    }

    private boolean isClientInputReference(String source) {
        String value = cleanSourceSurface(source);
        return value.isBlank()
                || REFERENCE.matcher(value).matches()
                || value.matches("^(?:选择|选中|挑选)(?:本地)?(?:文件|文件夹|内容)(?:后)?$")
                || Set.of(
                "文件", "文件夹", "本地文件", "本地文件夹", "本地资料", "附件",
                "这个文件", "这些文件", "所选文件", "选中的文件", "刚选的文件", "刚才选择的文件",
                "设备里的文件", "手机里的文件"
        ).contains(value);
    }

    private String genericResultType(String value) {
        String normalized = value == null ? "" : value.trim();
        normalized = LEADING_SINGLE.matcher(normalized).replaceFirst("");
        if (GENERIC_FILES.contains(normalized)) {
            return "FILE";
        }
        if (normalized.matches("^(?:图片|照片|相片|截图|视频|视屏|影片|音频|音乐|文档|压缩包)(?:类|类型|类别)?(?:的)?(?:文件|资料)?$")) {
            return "FILE";
        }
        if (normalized.endsWith("文件")
                && GENERIC_FILES.contains(normalized.substring(0, normalized.length() - "文件".length()))) {
            return "FILE";
        }
        if (GENERIC_FOLDERS.contains(normalized)) {
            return "FOLDER";
        }
        if (GENERIC_ANY.contains(normalized)) {
            return "ANY";
        }
        return "";
    }

    private String inferResultType(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (normalized.endsWith("文件夹") || normalized.endsWith("目录")) {
            return "FOLDER";
        }
        if (normalized.matches(".*\\.[a-z0-9]{1,16}$") || GENERIC_FILES.contains(normalized)) {
            return "FILE";
        }
        return "ANY";
    }

    private boolean rootAlias(String value) {
        return Set.of("根", "根目录", "根文件夹", "云盘根目录", "我的云盘", "顶层目录", "最外层", "/")
                .contains(value);
    }

    private boolean currentAlias(String value) {
        return Set.of("当前目录", "当前文件夹").contains(value);
    }

    private String stripCourtesy(String value) {
        return normalize(value).replaceFirst("^(?:请|麻烦|帮我)+", "");
    }

    private String stripObjectPrefix(String value) {
        return cleanSourceSurface(value)
                .replaceFirst("^(批量|统一)(?:把|将)", "$1")
                .replaceFirst("^(?:把|将)", "");
    }

    private String cleanSourceSurface(String value) {
        return normalize(value).replaceFirst("^(?:请)?(?:把|将)", "");
    }

    private String cleanDestination(String value) {
        return normalize(value)
                .replaceFirst("^(?:到|至|进|入)", "")
                .replaceFirst("(?:吧|中|里|下|内)$", "");
    }

    private String cleanName(String value) {
        return normalize(value)
                .replaceFirst("^[“\"']", "")
                .replaceFirst("[”\"']$", "");
    }

    private String normalize(String value) {
        return TextSupport.compactOutsideQuotedNames(normalizePreservingSpaces(value));
    }

    private String normalizePreservingSpaces(String value) {
        return value == null
                ? ""
                : value.trim().replaceAll("[，。！？!?；;]+$", "");
    }

    enum NameKind {
        NONE,
        EXPLICIT,
        LEXICAL,
        GENERIC,
        REFERENCE
    }

    enum Quantifier {
        SINGLE,
        EXPLICIT_ALL,
        IMPLICIT_SET,
        UNSPECIFIED
    }

    record NodeSelector(
            String name,
            NameKind nameKind,
            String resultType,
            String category,
            String scopeType,
            String folderSurface,
            Quantifier quantifier
    ) {
        static NodeSelector empty() {
            return new NodeSelector("", NameKind.NONE, "ANY", "", "ALL", "", Quantifier.UNSPECIFIED);
        }
    }

    record Destination(String scopeType, String surface, boolean literal) {
        static Destination empty() {
            return new Destination("ALL", "", false);
        }
    }

    record FolderCreation(String parent, String name) {}

    private record MoveArguments(String source, String destination) {}

    record Resolution(
            String operation,
            NodeSelector source,
            Destination destination,
            String newName,
            String clarificationReason,
            String clarificationQuestion,
            List<String> clarificationSuggestions
    ) {
        boolean needsClarification() {
            return clarificationQuestion != null && !clarificationQuestion.isBlank();
        }

        Resolution withSource(NodeSelector replacement) {
            return new Resolution(
                    operation,
                    replacement,
                    destination,
                    newName,
                    clarificationReason,
                    clarificationQuestion,
                    clarificationSuggestions
            );
        }
    }

    private record ScopedSurface(
            String scopeType,
            String folderSurface,
            String objectSurface,
            boolean scoped
    ) {
    }

    private record QuantifiedSurface(String surface, boolean explicitAll) {
    }

    private record ExplicitName(String name, String resultType) {
    }

    @FunctionalInterface
    private interface SourceExtractor {
        String extract(String text);
    }
}
