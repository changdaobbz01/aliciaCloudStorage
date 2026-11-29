package com.alicia.cloudstorage.rag.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.alicia.cloudstorage.rag.assistant.RecognitionTrace.Outcome;
import static com.alicia.cloudstorage.rag.assistant.RecognitionTrace.Stage;

@Service
public class IntentRecognitionService {

    private static final String SCHEMA_VERSION = "intent_recognition_v1";
    private static final Pattern MOVE_REQUEST = Pattern.compile(
            "移动到|移到|挪到|转移到|搬到|归档到|放到|移动至|移至|挪至|转移至|搬至|归档至|放进|move\\s+to",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern SEARCH_REQUEST = Pattern.compile(
            "找|查|搜索|检索|搜一下|查一下|定位|列出|显示|展示|search|find",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern CLIENT_INPUT_REFERENCE = Pattern.compile(
            "本地|手机|设备|客户端|附件|刚选|选中的文件",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    private final IntentModelClient modelClient;
    private final IntentRouter intentRouter;
    private final SemanticFrameResolver semanticFrameResolver;
    private final SemanticExampleRetriever semanticExampleRetriever;
    private final SemanticCapabilityBoundaryGuard capabilityBoundaryGuard;
    private final SemanticRecognitionArbiter recognitionArbiter;
    private final OperationArgumentResolver operationArgumentResolver = new OperationArgumentResolver();
    private final NonExecutableRequestGuard nonExecutableRequestGuard = new NonExecutableRequestGuard();
    private final ResponseOnlyConversationFollowUpGuard conversationFollowUpGuard =
            new ResponseOnlyConversationFollowUpGuard();
    private final ContextualOperationFollowUpGuard operationFollowUpGuard =
            new ContextualOperationFollowUpGuard();
    private final AssistantResponsePolicy responsePolicy;
    private final AssistantReplyPolisher replyPolisher;
    private final List<ResponseTemplate> responseTemplates;
    private final Map<String, String> personaPlaceholders;

    @Autowired
    public IntentRecognitionService(
            IntentModelClient modelClient,
            IntentRouter intentRouter,
            RagConfigLoader configLoader,
            AssistantReplyPolisher replyPolisher,
            FileQueryPlanResolver fileQueryPlanResolver,
            SemanticFrameResolver semanticFrameResolver,
            SemanticExampleRetriever semanticExampleRetriever,
            SemanticCapabilityBoundaryGuard capabilityBoundaryGuard
    ) {
        this.modelClient = modelClient;
        this.intentRouter = intentRouter;
        this.semanticFrameResolver = semanticFrameResolver == null
                ? new SemanticFrameResolver()
                : semanticFrameResolver;
        this.semanticExampleRetriever = semanticExampleRetriever == null
                ? new CorpusSemanticExampleRetriever(configLoader)
                : semanticExampleRetriever;
        this.capabilityBoundaryGuard = capabilityBoundaryGuard == null
                ? new SemanticCapabilityBoundaryGuard(configLoader)
                : capabilityBoundaryGuard;
        this.recognitionArbiter = new SemanticRecognitionArbiter(configLoader);
        this.responsePolicy = new AssistantResponsePolicy(configLoader);
        this.replyPolisher = replyPolisher == null ? AssistantReplyPolisher.noop() : replyPolisher;
        this.responseTemplates = loadResponseTemplates(configLoader);
        this.personaPlaceholders = loadPersonaPlaceholders(configLoader);
    }

    public IntentRecognitionService(
            IntentModelClient modelClient,
            IntentRouter intentRouter,
            RagConfigLoader configLoader,
            AssistantReplyPolisher replyPolisher,
            FileQueryPlanResolver fileQueryPlanResolver,
            SemanticFrameResolver semanticFrameResolver,
            SemanticExampleRetriever semanticExampleRetriever
    ) {
        this(
                modelClient,
                intentRouter,
                configLoader,
                replyPolisher,
                fileQueryPlanResolver,
                semanticFrameResolver,
                semanticExampleRetriever,
                new SemanticCapabilityBoundaryGuard(configLoader)
        );
    }

    public IntentRecognitionService(
            IntentModelClient modelClient,
            IntentRouter intentRouter,
            RagConfigLoader configLoader,
            AssistantReplyPolisher replyPolisher,
            FileQueryPlanResolver fileQueryPlanResolver,
            SemanticFrameResolver semanticFrameResolver
    ) {
        this(
                modelClient,
                intentRouter,
                configLoader,
                replyPolisher,
                fileQueryPlanResolver,
                semanticFrameResolver,
                new CorpusSemanticExampleRetriever(configLoader)
        );
    }

    public IntentRecognitionService(
            IntentModelClient modelClient,
            IntentRouter intentRouter,
            RagConfigLoader configLoader,
            AssistantReplyPolisher replyPolisher,
            FileQueryPlanResolver fileQueryPlanResolver
    ) {
        this(modelClient, intentRouter, configLoader, replyPolisher, fileQueryPlanResolver, new SemanticFrameResolver());
    }

    public IntentRecognitionService(
            IntentModelClient modelClient,
            IntentRouter intentRouter,
            RagConfigLoader configLoader,
            AssistantReplyPolisher replyPolisher
    ) {
        this(modelClient, intentRouter, configLoader, replyPolisher, FileQueryPlanResolver.defaults());
    }

    public IntentRecognitionService(
            IntentModelClient modelClient,
            IntentRouter intentRouter,
            RagConfigLoader configLoader
    ) {
        this(modelClient, intentRouter, configLoader, AssistantReplyPolisher.noop());
    }

    public IntentRecognitionResponse recognize(String message) {
        return recognize(message, null, AssistantClientContext.empty());
    }

    IntentRecognitionResponse recognizeLocal(String message, String reason) {
        return fromFallback(message, reason);
    }

    IntentRecognitionResponse polishGeneratedReply(String message, IntentRecognitionResponse response) {
        if (response == null || response.assistantText() == null || response.assistantText().isBlank()) {
            return response;
        }
        IntentRouter.IntentDefinition intent = validIntent(response.intentId());
        String actionType = response.actionDraft() == null ? "none" : response.actionDraft().type();
        long started = RecognitionTrace.tick();
        String polished = replyPolisher.polish(new AssistantReplyPolisher.PolishRequest(
                        message,
                        response.intentId(),
                        response.intentName(),
                        response.taskType(),
                        response.nextAction(),
                        actionType,
                        response.safety() == null ? "none" : response.safety().risk(),
                        response.safety() != null && response.safety().requiresConfirmation(),
                        response.missingSlots(),
                        response.assistantText()
                ))
                .map(String::trim)
                .filter(text -> isSafeAssistantText(text, intent))
                .filter(text -> responsePolicy.evaluate(
                        message,
                        text,
                        response.intentId(),
                        actionType,
                        response.nextAction()
                ).allowed())
                .orElse("");
        RecognitionTrace.mark(Stage.REPLY, polished.isBlank() ? Outcome.SKIPPED : Outcome.REWRITTEN, started);
        return polished.isBlank() ? response : response.withAssistantText(polished);
    }

    public IntentRecognitionResponse recognize(
            String message,
            AssistantConversationState conversation,
            AssistantClientContext clientContext
    ) {
        return recognize(message, conversation, clientContext, null);
    }

    IntentRecognitionResponse recognize(
            String message,
            AssistantConversationState conversation,
            AssistantClientContext clientContext,
            String deterministicReason
    ) {
        long stageStarted = RecognitionTrace.tick();
        var cancellation = nonExecutableRequestGuard.explicitCancellation(
                TextSupport.maskQuotedNodeNames(message == null ? "" : message.strip()), conversation);
        if (cancellation.isPresent()) {
            IntentRecognitionResponse response = nonExecutableResponse(message, cancellation.get());
            RecognitionTrace.decision(Stage.NON_EXECUTABLE_GUARD, Outcome.BLOCKED, stageStarted, response);
            return response;
        }
        var followUpDecision = conversationFollowUpGuard.evaluate(message, conversation);
        if (followUpDecision.isPresent()) {
            IntentRecognitionResponse response = responseOnlyConversationResponse(message, followUpDecision.get());
            RecognitionTrace.decision(Stage.FOLLOW_UP_GUARD, Outcome.BLOCKED, stageStarted, response);
            return response;
        }
        RecognitionTrace.mark(Stage.FOLLOW_UP_GUARD, Outcome.NO_MATCH, stageStarted);
        stageStarted = RecognitionTrace.tick();
        var operationFollowUpDecision = operationArgumentResolver.renameInsteadOfDelete(message)
                .map(rename -> new ContextualOperationFollowUpGuard.Decision(
                        "rename_instead_of_delete", "file_rename", "NEW_TASK", "RENAME",
                        Map.of("target_name", rename.source().name(), "new_name", rename.newName(),
                                "result_type", rename.source().resultType())))
                .or(() -> operationArgumentResolver.deferredQuotedRename(message)
                        .map(rename -> new ContextualOperationFollowUpGuard.Decision(
                                "quoted_rename_source", "file_rename", "NEW_TASK", "RENAME",
                                Map.of("target_name", rename.source().name(), "result_type", rename.source().resultType()))))
                .or(() -> operationArgumentResolver.directQuotedMove(message)
                        .map(move -> new ContextualOperationFollowUpGuard.Decision(
                                "quoted_move_arguments", "node_move", "NEW_TASK", "MOVE",
                                Map.of("target_name", move.source().name(), "result_type", move.source().resultType(),
                                        "target_folder", move.destination().surface(),
                                        OperationArgumentResolver.LITERAL_MOVE_DESTINATION, true))))
                .or(() -> operationArgumentResolver.quotedFolderCreation(message)
                        .map(folder -> new ContextualOperationFollowUpGuard.Decision(
                                "quoted_folder_name", "folder_create", "NEW_TASK", "CREATE_FOLDER",
                                Map.of("new_folder_name", folder.name(), "target_folder", folder.parent()))))
                .or(() -> operationFollowUpGuard.evaluate(message, conversation));
        RecognitionTrace.mark(Stage.OPERATION_FOLLOW_UP,
                operationFollowUpDecision.isPresent() ? Outcome.CONTINUED : Outcome.NO_MATCH, stageStarted);
        stageStarted = RecognitionTrace.tick();
        var nonExecutableDecision = operationFollowUpDecision.isEmpty()
                ? nonExecutableRequestGuard.evaluate(message, conversation)
                : Optional.<NonExecutableRequestGuard.Decision>empty();
        boolean requiresLocalSemanticResolution = nonExecutableDecision
                .map(NonExecutableRequestGuard.Decision::requiresSemanticResolution)
                .orElse(false);
        boolean moveContext = conversation != null && "MOVE".equals(conversation.semanticFrame().operation());
        boolean canClarifyDestination = nonExecutableDecision.isEmpty() || requiresLocalSemanticResolution
                || "unresolved_reference".equals(nonExecutableDecision.orElseThrow().id());
        if (canClarifyDestination && operationArgumentResolver.hasConflictingMoveDestinations(
                message, moveContext, moveContext && conversation.pendingSlots().contains("target_folder")
        )) {
            IntentRecognitionResponse response = conflictingMoveDestinationsResponse(message, conversation);
            RecognitionTrace.decision(Stage.NON_EXECUTABLE_GUARD, Outcome.BLOCKED, stageStarted, response);
            return response;
        }
        if (nonExecutableDecision.isPresent() && !requiresLocalSemanticResolution) {
            IntentRecognitionResponse response = nonExecutableResponse(message, nonExecutableDecision.get());
            RecognitionTrace.decision(Stage.NON_EXECUTABLE_GUARD, Outcome.BLOCKED, stageStarted, response);
            return response;
        }
        RecognitionTrace.mark(Stage.NON_EXECUTABLE_GUARD,
                requiresLocalSemanticResolution ? Outcome.LOCAL : Outcome.NO_MATCH, stageStarted);
        if (deterministicReason != null && !requiresLocalSemanticResolution && operationFollowUpDecision.isEmpty()) {
            return recognizeLocal(message, deterministicReason);
        }
        AssistantClientContext safeClientContext = clientContext == null
                ? AssistantClientContext.empty()
                : clientContext;
        stageStarted = RecognitionTrace.tick();
        SemanticCapabilityBoundaryGuard.BoundaryDecision configuredBoundary = operationFollowUpDecision.isEmpty()
                ? capabilityBoundaryGuard.evaluate(message).orElse(null)
                : null;
        RecognitionTrace.mark(Stage.CAPABILITY_GUARD, configuredBoundary == null ? Outcome.NO_MATCH : Outcome.BLOCKED, stageStarted);
        stageStarted = RecognitionTrace.tick();
        boolean invokeModel = operationFollowUpDecision.isEmpty()
                && configuredBoundary == null
                && !requiresLocalSemanticResolution;
        IntentModelClient.ModelIntentResult modelResult = invokeModel
                ? modelClient.recognize(
                                new IntentModelClient.IntentModelRequest(
                                        message,
                                        semanticContext(conversation, safeClientContext)
                                )
                        )
                        .orElse(null)
                : null;
        RecognitionTrace.mark(Stage.MODEL_RESULT, modelResult != null ? Outcome.SUCCESS
                : invokeModel ? Outcome.UNAVAILABLE : Outcome.SKIPPED, stageStarted);
        if (modelResult != null) {
            RecognitionTrace.modelProposal(RecognitionTrace.tick(), modelResult.payload());
        }
        String fallbackReason;
        if (operationFollowUpDecision.isPresent()) {
            fallbackReason = "local_structure:contextual_operation_follow_up:"
                    + operationFollowUpDecision.orElseThrow().id();
        } else if (requiresLocalSemanticResolution) {
            fallbackReason = "non_executable_guard:" + nonExecutableDecision.orElseThrow().id();
        } else if (configuredBoundary == null) {
            fallbackReason = "DeepSeek 未配置或暂时不可用";
        } else {
            fallbackReason = "配置能力边界命中：" + configuredBoundary.id();
        }
        stageStarted = RecognitionTrace.tick();
        IntentRouter.IntentRouteResult localRoute = semanticFallbackRoute(message, intentRouter.route(message));
        RecognitionTrace.localRoute(stageStarted, localRoute);
        IntentRecognitionResponse response = modelResult == null
                ? fromFallback(message, fallbackReason, localRoute)
                : fromModel(message, modelResult);
        stageStarted = RecognitionTrace.tick();
        boolean guardedByBoundary = configuredBoundary != null
                || localRoute.reason().startsWith("语料能力边界命中");
        SemanticRecognitionArbiter.ArbitrationDecision arbitration = recognitionArbiter.decide(message, response, localRoute);
        boolean guardedByLocalRoute = arbitration.useLocalRoute();
        if (guardedByBoundary || guardedByLocalRoute) {
            IntentRecognitionResponse modelResponse = response;
            String policyFallbackReason;
            if (configuredBoundary != null) {
                policyFallbackReason = "capability_boundary:" + configuredBoundary.id();
            } else if (guardedByBoundary && modelResult != null) {
                policyFallbackReason = "model_succeeded:semantic_boundary";
            } else if (guardedByLocalRoute && modelResult != null) {
                policyFallbackReason = "model_succeeded:local_policy:" + arbitration.reason();
            } else {
                policyFallbackReason = fallbackReason;
            }
            response = fromFallback(
                    message,
                    policyFallbackReason,
                    localRoute
            );
            if (!guardedByBoundary
                    && modelResult != null
                    && !"fallback".equals(modelResponse.intentId())) {
                response = preservePolicyCompliantModelText(message, response, modelResponse);
            }
        } else if (arbitration.useLocalStructure()) {
            IntentRecognitionResponse modelResponse = response;
            response = rebuildForConversation(
                    response,
                    localRoute.intent(),
                    localRouteEntities(localRoute),
                    "语义结构由高置信配置规则复核：" + arbitration.reason()
            );
            if (!hasCompatibleGrounding(response, modelResponse)) {
                IntentRouter.IntentDefinition intent = validIntent(response.intentId());
                response = response.withAssistantText(templateText(
                        message,
                        intent,
                        response.nextAction(),
                        response.missingSlots()
                ));
            }
        }
        RecognitionTrace.decision(Stage.ARBITRATION, guardedByBoundary ? Outcome.BLOCKED
                : guardedByLocalRoute || modelResult == null ? Outcome.LOCAL
                : arbitration.useLocalStructure() ? Outcome.LOCAL_STRUCTURE : Outcome.MODEL, stageStarted, response);
        stageStarted = RecognitionTrace.tick();
        if (operationFollowUpDecision.isPresent()) {
            ContextualOperationFollowUpGuard.Decision decision = operationFollowUpDecision.orElseThrow();
            response = rebuildForConversation(
                    response,
                    decision.intentId(),
                    decision.entities(),
                    "用户正在显式修正或恢复先前的文件操作。"
            );
            guardedByBoundary = false;
            guardedByLocalRoute = false;
        }
        Map<String, Object> modelPayload = modelResult == null
                || guardedByBoundary
                || arbitration.useLocalStructure()
                ? Map.of()
                : modelResult.payload();
        SemanticFrame semanticFrame = configuredBoundary == null
                ? semanticFrameResolver.resolve(
                        message,
                        response,
                        conversation,
                        safeClientContext,
                        modelPayload
                )
                : capabilityBoundaryFrame(configuredBoundary);
        if (operationFollowUpDecision.isPresent()) {
            semanticFrame = operationFollowUpDecision.orElseThrow().applyTo(semanticFrame);
        }
        if ("CANCELLATION".equals(semanticFrame.relation())) {
            IntentRecognitionResponse cancelled = cancelledOperationResponse(message);
            RecognitionTrace.decision(Stage.SEMANTIC_FRAME, Outcome.BLOCKED, stageStarted, cancelled);
            return cancelled;
        }

        if (!guardedByBoundary
                && !"file_search".equals(response.intentId())
                && List.of("SEARCH", "LIST_CHILDREN").contains(semanticFrame.operation())) {
            response = rebuildForConversation(
                    response,
                    "file_search",
                    semanticFrameResolver.entitiesForFrame(response, semanticFrame),
                    "根据统一语义帧补全为文件查询。"
            );
        } else if (semanticFrameResolver.shouldReusePreviousIntent(semanticFrame, response, conversation)) {
            response = rebuildForConversation(
                    response,
                    conversation.pendingIntentId(),
                    semanticFrameResolver.entitiesForFrame(response, semanticFrame),
                    "用户正在修正或补充上一轮语义。"
            );
        }

        String reconciledIntentId = semanticFrameResolver.reconciledIntentId(message, response, semanticFrame);
        if (!reconciledIntentId.equals(response.intentId())) {
            response = rebuildForConversation(
                    response,
                    reconciledIntentId,
                    semanticFrameResolver.entitiesForFrame(response, semanticFrame),
                    "统一参数解析确认目标是字面节点名称，已从集合操作纠正为单节点操作。"
            );
        }

        Map<String, Object> entities = configuredBoundary == null
                ? semanticFrameResolver.entitiesForFrame(response, semanticFrame)
                : Map.of();
        long boundaryStarted = RecognitionTrace.tick();
        var semanticBoundary = configuredBoundary == null
                ? capabilityBoundaryGuard.evaluateSemanticContract(
                        response.intentId(),
                        semanticFrame.operation(),
                        entities
                )
                : Optional.<SemanticCapabilityBoundaryGuard.BoundaryDecision>empty();
        if (semanticBoundary.isPresent()) {
            configuredBoundary = semanticBoundary.get();
            guardedByBoundary = true;
            response = fromFallback(message, "capability_boundary:" + configuredBoundary.id(), localRoute);
            semanticFrame = capabilityBoundaryFrame(configuredBoundary);
            entities = Map.of();
        }
        RecognitionTrace.mark(Stage.CAPABILITY_GUARD, semanticBoundary.isPresent() ? Outcome.BLOCKED
                : configuredBoundary == null ? Outcome.NO_MATCH : Outcome.SKIPPED, boundaryStarted);
        if (!guardedByBoundary) {
            entities = normalizeQuotedName(message, response.intentId(), omitDeferredName(message, response.intentId(), entities));
            response = rebuildForConversation(
                    response,
                    response.intentId(),
                    entities,
                    "最终语义帧已完成参数校验并同步规划状态。"
            );
            entities = response.entities();
        }
        ActionDraft actionDraft = guardedByBoundary
                ? new ActionDraft("none", Map.of(), false)
                : semanticFrameResolver.actionDraftFor(response, semanticFrame, entities);
        if (ExecutableConstraintGuard.deniesAction(message, actionDraft.type())) {
            response = response.withCapabilityBoundary("explicitly_negated_action",
                    "请明确最后要做的操作和对象。", "当前不会提交你明确排除的操作。");
            RecognitionTrace.decision(Stage.SEMANTIC_FRAME, Outcome.BLOCKED, stageStarted, response);
            return response;
        }
        response = response.withSemanticFrame(semanticFrame, entities, actionDraft);
        if (semanticFrame.needsClarification()) {
            response = response.withSemanticClarification(semanticFrame);
        }
        if (configuredBoundary != null) {
            response = response.withCapabilityBoundary(
                    configuredBoundary.id(),
                    configuredBoundary.userMessage(),
                    configuredBoundary.guidance()
            );
        }
        RecognitionTrace.decision(Stage.SEMANTIC_FRAME,
                guardedByBoundary ? Outcome.BLOCKED : semanticFrame.needsClarification() ? Outcome.CLARIFIED : Outcome.OBSERVED,
                stageStarted, response);
        return enforceResponsePolicy(message, response);
    }

    IntentRecognitionResponse cancelledOperationResponse(String message) {
        return responseOnlyResponse(message, "non_executable_guard:cancelled_operation",
                "assistant_acknowledgement", "CANCELLATION", "RESPOND",
                "这项操作已取消。如需重新操作，请说明要做的事和目标。", Map.of());
    }

    private IntentRecognitionResponse nonExecutableResponse(
            String message,
            NonExecutableRequestGuard.Decision decision
    ) {
        return responseOnlyResponse(
                message,
                "non_executable_guard:" + decision.id(),
                decision.intentId(),
                decision.relation(),
                decision.operation(),
                decision.assistantText(),
                decision.entities()
        );
    }

    private IntentRecognitionResponse responseOnlyConversationResponse(
            String message,
            ResponseOnlyConversationFollowUpGuard.Decision decision
    ) {
        return responseOnlyResponse(
                message,
                "conversation_follow_up_guard:" + decision.id(),
                decision.intentId(),
                decision.relation(),
                decision.operation(),
                decision.assistantText()
        );
    }

    private IntentRecognitionResponse responseOnlyResponse(
            String message,
            String marker,
            String intentId,
            String relation,
            String operation,
            String assistantText,
            Map<String, Object> entities
    ) {
        Map<String, Object> safeEntities = entities == null ? Map.of() : Map.copyOf(entities);
        IntentRecognitionResponse base = fromFallback(message, marker);
        IntentRecognitionResponse response = rebuildForConversation(
                base,
                intentId,
                safeEntities,
                marker
        );
        SemanticFrame frame = new SemanticFrame(
                SemanticFrame.VERSION,
                relation,
                operation,
                SemanticFrame.Query.empty(),
                SemanticFrame.Scope.empty(),
                SemanticFrame.Reference.empty(),
                1.0,
                List.of(),
                SemanticFrame.Clarification.empty()
        );
        return enforceResponsePolicy(
                message,
                response.withSemanticFrame(frame, safeEntities, new ActionDraft("none", Map.of(), false))
                        .withAssistantText(assistantText)
        );
    }

    private IntentRecognitionResponse conflictingMoveDestinationsResponse(
            String message, AssistantConversationState conversation
    ) {
        String reason = "non_executable_guard:conflicting_move_destinations";
        var source = operationArgumentResolver.literalMoveSource(message);
        Map<String, Object> known = new LinkedHashMap<>();
        if (source.isPresent()) {
            known.put("target_name", source.get().name());
            known.put("result_type", source.get().resultType());
        } else if (conversation != null && "MOVE".equals(conversation.semanticFrame().operation())
                && operationArgumentResolver.resolve(message, "MOVE").isEmpty()) {
            known.putAll(conversation.entities());
            known.remove("target_folder");
        }
        String question = known.containsKey("target_name")
                ? "这次移动有多个备选目的地。请选择一个目标文件夹。"
                : "这次移动有多个备选目的地。请说明要移动的对象，并选择一个目标文件夹。";
        var response = rebuildForConversation(fromFallback(message, reason), "node_move", known, reason);
        SemanticFrame frame = new SemanticFrame(
                SemanticFrame.VERSION, "NEW_TASK", "MOVE", SemanticFrame.Query.empty(), SemanticFrame.Scope.empty(),
                SemanticFrame.Reference.empty(), 1.0, List.of(),
                new SemanticFrame.Clarification("conflicting_move_destinations", question, List.of())
        );
        return enforceResponsePolicy(message,
                response.withSemanticFrame(frame, response.entities(), new ActionDraft("none", Map.of(), false))
                        .withSemanticClarification(frame));
    }

    private IntentRecognitionResponse responseOnlyResponse(
            String message,
            String marker,
            String intentId,
            String relation,
            String operation,
            String assistantText
    ) {
        return responseOnlyResponse(
                message,
                marker,
                intentId,
                relation,
                operation,
                assistantText,
                Map.of()
        );
    }

    private SemanticFrame capabilityBoundaryFrame(
            SemanticCapabilityBoundaryGuard.BoundaryDecision decision
    ) {
        return new SemanticFrame(
                SemanticFrame.VERSION,
                "NEW_TASK",
                "UNKNOWN",
                SemanticFrame.Query.empty(),
                SemanticFrame.Scope.empty(),
                SemanticFrame.Reference.empty(),
                1.0,
                List.of(decision.id()),
                new SemanticFrame.Clarification(
                        decision.reason(),
                        decision.guidance(),
                        List.of()
                )
        );
    }

    private Map<String, Object> semanticContext(
            AssistantConversationState conversation,
            AssistantClientContext clientContext
    ) {
        Map<String, Object> context = new LinkedHashMap<>();
        if (conversation != null) {
            context.put("conversation_id", conversation.conversationId());
            context.put("turn_index", conversation.turnIndex());
            context.put("pending_intent_id", conversation.pendingIntentId());
            context.put("pending_entities", conversation.entities());
            context.put("pending_slots", conversation.pendingSlots());
            AssistantConversationFocus focus = conversation.focus();
            if (focus != null) {
                context.put("focus_kind", focus.focusKind());
                context.put("focus_action_type", focus.actionType());
                context.put("focus_entities", focus.entities());
                context.put("selected_candidate", candidateContext(focus.effectiveCandidate()));
                context.put("candidates", focus.candidateBinding() == null
                        ? List.of()
                        : focus.candidateBinding().candidates().stream()
                        .map(this::candidateContext)
                        .toList());
            }
        }
        context.put("client_context", Map.of(
                "current_folder_id", clientContext.currentFolderId() == null ? "" : clientContext.currentFolderId(),
                "current_folder_path", clientContext.currentFolderPath(),
                "available_client_inputs", clientContext.availableClientInputs()
        ));
        return Map.copyOf(context);
    }

    private Map<String, Object> candidateContext(CandidateItem candidate) {
        if (candidate == null) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", candidate.name());
        result.put("type", candidate.type());
        result.put("path", candidate.path());
        result.put("extension", candidate.extension());
        result.put("updated_at", candidate.updatedAt());
        if (candidate.size() != null) {
            result.put("size", candidate.size());
        }
        return Map.copyOf(result);
    }

    private IntentRecognitionResponse fromModel(String message, IntentModelClient.ModelIntentResult result) {
        Map<String, Object> payload = result.payload();
        String intentId = stringValue(payload, "intent_id", stringValue(payload, "intent", "fallback"));
        IntentRouter.IntentDefinition intent = validIntent(intentId);
        Map<String, Object> entities = sanitizeSlotMap(objectMap(payload.get("entities")), intent.allowedSlots());
        List<String> requiredSlots = intent.requiredSlots();
        List<String> modelMissingSlots = normalizeAllowedSlots(stringList(payload.get("missing_slots")), intent.allowedSlots());
        List<String> missingSlots = missingSlots(requiredSlots, entities);
        String nextAction = normalizeNextAction(intent, missingSlots);
        String risk = normalizeRisk(intent.risk());
        boolean requiresConfirmation = intent.requiresConfirmation();
        String assistantText = assistantText(message, payload, intent, nextAction, missingSlots, modelMissingSlots);
        String clarificationQuestion = clarificationQuestion(intent, missingSlots);

        return new IntentRecognitionResponse(
                UUID.randomUUID().toString(),
                SCHEMA_VERSION,
                result.templateId(),
                result.provider(),
                result.model(),
                message,
                intent.id(),
                stringValue(payload, "intent_name", intent.name()),
                stringValue(payload, "task_type", intent.taskType()),
                confidence(payload),
                stringValue(payload, "user_goal", message),
                stringValue(payload, "normalized_query", message),
                entities,
                requiredSlots,
                missingSlots,
                nextAction,
                new SafetyDecision(
                        risk,
                        requiresConfirmation,
                        false,
                        safetyReason(intent.actionType(), risk)
                ),
                actionDraft(payload.get("action_draft"), intent, entities),
                BackendActionDraft.skipped("not_requested", "用户尚未确认，未生成后端请求草稿。"),
                ActionPlan.skipped("understanding", "ActionPlan 尚未生成。"),
                assistantText,
                clarificationQuestion,
                stringValue(payload, "reason", ""),
                "",
                CandidateBindingResult.skipped("not_requested", "候选绑定尚未执行。"),
                null
        );
    }

    public IntentRecognitionResponse rebuildForConversation(
            IntentRecognitionResponse baseResponse,
            String intentId,
            Map<String, Object> mergedEntities,
            String conversationReason
    ) {
        IntentRouter.IntentDefinition intent = validIntent(intentId);
        Map<String, Object> entities = sanitizeSlotMap(mergedEntities, intent.allowedSlots());
        List<String> missingSlots = missingSlots(intent.requiredSlots(), entities);
        String nextAction = normalizeNextAction(intent, missingSlots);
        String risk = normalizeRisk(intent.risk());
        String reason = conversationReason == null || conversationReason.isBlank()
                ? baseResponse.reason()
                : conversationReason;

        return new IntentRecognitionResponse(
                baseResponse.id(),
                SCHEMA_VERSION,
                baseResponse.templateId(),
                baseResponse.provider(),
                baseResponse.model(),
                baseResponse.message(),
                intent.id(),
                intent.name(),
                intent.taskType(),
                baseResponse.confidence(),
                baseResponse.userGoal(),
                baseResponse.normalizedQuery(),
                entities,
                intent.requiredSlots(),
                missingSlots,
                nextAction,
                new SafetyDecision(
                        risk,
                        intent.requiresConfirmation(),
                        false,
                        safetyReason(intent.actionType(), risk)
                ),
                fallbackActionDraft(intent, entities),
                BackendActionDraft.skipped("not_requested", "用户尚未确认，未生成后端请求草稿。"),
                ActionPlan.skipped("understanding", "ActionPlan 尚未生成。"),
                rebuiltAssistantText(baseResponse, intent, nextAction, missingSlots),
                clarificationQuestion(intent, missingSlots),
                reason,
                baseResponse.fallbackReason(),
                CandidateBindingResult.skipped("not_requested", "候选绑定尚未执行。"),
                null,
                baseResponse.semanticFrame(),
                baseResponse.interaction()
        );
    }

    public IntentRecognitionResponse withFlowState(
            IntentRecognitionResponse response,
            String nextAction,
            String reason
    ) {
        if (response == null) {
            return null;
        }
        String safeNextAction = intentRouter.isAllowedNextAction(nextAction) ? nextAction : response.nextAction();
        String safeReason = reason == null || reason.isBlank() ? response.reason() : reason;
        IntentRouter.IntentDefinition intent = validIntent(response.intentId());
        return new IntentRecognitionResponse(
                response.id(),
                response.schemaVersion(),
                response.templateId(),
                response.provider(),
                response.model(),
                response.message(),
                response.intentId(),
                response.intentName(),
                response.taskType(),
                response.confidence(),
                response.userGoal(),
                response.normalizedQuery(),
                response.entities(),
                response.requiredSlots(),
                response.missingSlots(),
                safeNextAction,
                response.safety(),
                response.actionDraft(),
                response.backendActionDraft(),
                response.actionPlan(),
                flowStateAssistantText(response, intent, safeNextAction),
                response.clarificationQuestion(),
                safeReason,
                response.fallbackReason(),
                response.candidateBinding(),
                response.conversation(),
                response.semanticFrame(),
                response.interaction()
        );
    }

    private IntentRecognitionResponse fromFallback(String message, String fallbackReason) {
        return fromFallback(message, fallbackReason, semanticFallbackRoute(message, intentRouter.route(message)));
    }

    private IntentRecognitionResponse fromFallback(
            String message, String fallbackReason, IntentRouter.IntentRouteResult route
    ) {
        IntentRouter.IntentDefinition intent = intentRouter.getIntent(route.intent());
        Map<String, Object> entities = sanitizeSlotMap(new LinkedHashMap<>(route.entities()), intent.allowedSlots());
        List<String> missingSlots = missingSlots(intent.requiredSlots(), entities);
        String nextAction = normalizeNextAction(intent, missingSlots);
        String assistantText = templateText(message, intent, nextAction, missingSlots);
        String risk = normalizeRisk(intent.risk());

        return new IntentRecognitionResponse(
                UUID.randomUUID().toString(),
                SCHEMA_VERSION,
                "local_fallback_intent_template",
                "local_fallback",
                "",
                message,
                intent.id(),
                intent.name(),
                intent.taskType(),
                route.confidence(),
                message,
                message,
                entities,
                intent.requiredSlots(),
                missingSlots,
                nextAction,
                new SafetyDecision(risk, intent.requiresConfirmation(), false, safetyReason(intent.actionType(), risk)),
                fallbackActionDraft(intent, entities),
                BackendActionDraft.skipped("not_requested", "用户尚未确认，未生成后端请求草稿。"),
                ActionPlan.skipped("understanding", "ActionPlan 尚未生成。"),
                assistantText,
                clarificationQuestion(intent, missingSlots),
                route.reason(),
                fallbackReason,
                CandidateBindingResult.skipped("not_requested", "候选绑定尚未执行。"),
                null
        );
    }

    private IntentRouter.IntentRouteResult semanticFallbackRoute(
            String message,
            IntentRouter.IntentRouteResult configuredRoute
    ) {
        if (configuredRoute == null) {
            return configuredRoute;
        }
        configuredRoute = predicateCollectionRoute(message, configuredRoute);
        List<SemanticExampleRetriever.SemanticExample> matches = semanticExampleRetriever.retrieve(message, 5)
                .stream()
                .filter(example -> intentRouter.hasIntent(example.intentId()))
                .toList();
        double supportedTopScore = matches.isEmpty() ? 0.0 : matches.get(0).score();
        List<SemanticExampleRetriever.SemanticBoundary> boundaries =
                semanticExampleRetriever.retrieveBoundaries(message, 1);
        double boundaryThreshold = "fallback".equals(configuredRoute.intent()) ? 0.58 : 0.99;
        if (!boundaries.isEmpty()
                && boundaries.get(0).score() >= boundaryThreshold
                && boundaries.get(0).score() >= supportedTopScore + 0.04) {
            return intentRouter.routeAs(
                    message,
                    "fallback",
                    Math.min(0.95, boundaries.get(0).score()),
                    "语料能力边界命中，需要澄清当前尚未支持的组合规则"
            );
        }
        if (matches.isEmpty() || supportedTopScore < 0.34) {
            return configuredRoute;
        }

        Map<String, Double> votes = new LinkedHashMap<>();
        for (SemanticExampleRetriever.SemanticExample match : matches) {
            votes.merge(match.intentId(), match.score() * match.score(), Double::sum);
        }
        List<Map.Entry<String, Double>> ranked = votes.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .toList();
        Map.Entry<String, Double> winner = ranked.get(0);
        double runnerUp = ranked.size() > 1 ? ranked.get(1).getValue() : 0.0;
        boolean strongTopMatch = matches.get(0).intentId().equals(winner.getKey())
                && matches.get(0).score() >= 0.48;
        boolean stableVote = winner.getValue() >= 0.30 && winner.getValue() - runnerUp >= 0.08;
        if (!strongTopMatch && !stableVote) {
            return configuredRoute;
        }

        if (!"fallback".equals(configuredRoute.intent())) {
            return configuredRoute;
        }

        double confidence = Math.min(0.89, Math.max(0.68, supportedTopScore));
        return intentRouter.routeAs(
                message,
                winner.getKey(),
                confidence,
                "语料检索高置信命中，由当前输入重新抽取执行参数"
        );
    }

    private IntentRouter.IntentRouteResult predicateCollectionRoute(
            String message,
            IntentRouter.IntentRouteResult configuredRoute
    ) {
        configuredRoute = extensionCollectionRoute(message, configuredRoute);
        configuredRoute = categoryCollectionRoute(message, configuredRoute);
        var predicate = NamePredicateParser.parse(message);
        if (predicate.isEmpty()) {
            String atomicIntentId = switch (configuredRoute.intent()) {
                case "collection_delete_by_name" -> "file_delete";
                case "collection_move_by_name" -> "node_move";
                case "collection_rename_add_prefix" -> "file_rename";
                default -> configuredRoute.intent();
            };
            if (!atomicIntentId.equals(configuredRoute.intent())) {
                return intentRouter.routeAs(
                        message,
                        atomicIntentId,
                        configuredRoute.confidence(),
                        "名称谓词解析未命中，按单节点操作保守处理"
                );
            }
            return configuredRoute;
        }
        boolean clientInput = CLIENT_INPUT_REFERENCE.matcher(message).find();
        String intentId = switch (configuredRoute.intent()) {
            case "file_delete" -> "collection_delete_by_name";
            case "collection_move_by_name" -> clientInput ? "file_upload" : configuredRoute.intent();
            case "node_move", "file_upload" -> MOVE_REQUEST.matcher(message).find()
                    && !clientInput
                    ? "collection_move_by_name"
                    : configuredRoute.intent();
            case "file_rename" -> configuredRoute.entities().containsKey("rename_prefix")
                    ? "collection_rename_add_prefix"
                    : configuredRoute.intent();
            case "fallback" -> MOVE_REQUEST.matcher(message).find() && !clientInput
                    ? "collection_move_by_name"
                    : SEARCH_REQUEST.matcher(message).find() ? "file_search" : configuredRoute.intent();
            default -> configuredRoute.intent();
        };
        if (intentId.equals(configuredRoute.intent())) {
            return configuredRoute;
        }
        return intentRouter.routeAs(
                message,
                intentId,
                Math.max(0.96, configuredRoute.confidence()),
                "统一名称谓词解析命中，按集合操作结构处理"
        );
    }

    private IntentRouter.IntentRouteResult categoryCollectionRoute(
            String message,
            IntentRouter.IntentRouteResult configuredRoute
    ) {
        if (!List.of("fallback", "node_move", "file_upload").contains(configuredRoute.intent())) {
            return configuredRoute;
        }
        if (CLIENT_INPUT_REFERENCE.matcher(message).find()) {
            return configuredRoute;
        }
        return operationArgumentResolver.resolve(message, "MOVE")
                .filter(arguments -> arguments.source().nameKind() == OperationArgumentResolver.NameKind.GENERIC)
                .filter(arguments -> arguments.source().quantifier() != OperationArgumentResolver.Quantifier.SINGLE)
                .filter(arguments -> !arguments.source().category().isBlank())
                .map(arguments -> intentRouter.routeAs(
                        message,
                        "collection_move_by_category",
                        Math.max(0.96, configuredRoute.confidence()),
                        "来源选择器命中内置文件类别，按集合移动结构处理"
                ))
                .orElse(configuredRoute);
    }

    private IntentRouter.IntentRouteResult extensionCollectionRoute(
            String message,
            IntentRouter.IntentRouteResult configuredRoute
    ) {
        if (!List.of("fallback", "node_move", "file_upload").contains(configuredRoute.intent())) {
            return configuredRoute;
        }
        if (CLIENT_INPUT_REFERENCE.matcher(message).find()) {
            return configuredRoute;
        }
        String extension = configuredRoute.entities().getOrDefault("extension", "").trim();
        if (extension.isBlank()) {
            return configuredRoute;
        }
        return operationArgumentResolver.resolve(message, "MOVE")
                .filter(arguments -> arguments.source().nameKind() == OperationArgumentResolver.NameKind.GENERIC)
                .filter(arguments -> arguments.source().quantifier() == OperationArgumentResolver.Quantifier.EXPLICIT_ALL)
                .map(arguments -> intentRouter.routeAs(
                        message,
                        "collection_move_by_extension",
                        Math.max(0.96, configuredRoute.confidence()),
                        "来源选择器命中显式扩展名集合，按集合移动结构处理"
                ))
                .orElse(configuredRoute);
    }

    private IntentRouter.IntentDefinition validIntent(String intentId) {
        return intentRouter.hasIntent(intentId) ? intentRouter.getIntent(intentId) : intentRouter.getIntent("fallback");
    }

    private Map<String, Object> objectMap(Object value) {
        if (!(value instanceof Map<?, ?> source)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, item) -> result.put(String.valueOf(key), item));
        return result;
    }

    private Map<String, Object> localRouteEntities(IntentRouter.IntentRouteResult localRoute) {
        Map<String, Object> entities = new LinkedHashMap<>();
        if (localRoute != null && localRoute.entities() != null) {
            entities.putAll(localRoute.entities());
        }
        return entities;
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> source)) {
            return List.of();
        }
        return source.stream()
                .map(String::valueOf)
                .map(String::trim)
                .filter(item -> !item.isBlank())
                .toList();
    }

    private List<String> missingSlots(List<String> requiredSlots, Map<String, Object> entities) {
        return requiredSlots.stream()
                .filter(slot -> !entities.containsKey(slot) || String.valueOf(entities.get(slot)).isBlank())
                .toList();
    }

    private Map<String, Object> omitDeferredName(String message, String intentId, Map<String, Object> entities) {
        String slot = switch (intentId) {
            case "folder_create", "folder_create_then_upload" -> "new_folder_name";
            case "file_rename" -> "new_name";
            default -> "";
        };
        if (slot.isEmpty() || !entities.containsKey(slot)) {
            return entities;
        }
        boolean unnamedSubdirectory = "folder_create".equals(intentId) && operationArgumentResolver.isUnnamedSubdirectory(message);
        if (!unnamedSubdirectory && !OperationArgumentResolver.defersOperationName(message)) {
            return entities;
        }
        Map<String, Object> remaining = new LinkedHashMap<>(entities);
        remaining.remove(slot);
        return remaining;
    }

    private Map<String, Object> normalizeQuotedName(String message, String intentId, Map<String, Object> entities) {
        if ("file_rename".equals(intentId)) {
            var rename = operationArgumentResolver.quotedRename(message);
            if (rename.isPresent()) {
                Map<String, Object> result = new LinkedHashMap<>(entities);
                result.put("target_name", rename.get().source().name());
                result.put("new_name", rename.get().newName());
                return result;
            }
        }
        if ("node_move".equals(intentId)) {
            var literal = operationArgumentResolver.resolve(message, "MOVE")
                    .map(OperationArgumentResolver.Resolution::destination)
                    .filter(OperationArgumentResolver.Destination::literal);
            if (literal.isPresent()) {
                Map<String, Object> result = new LinkedHashMap<>(entities);
                result.put("target_folder", literal.orElseThrow().surface());
                result.put(OperationArgumentResolver.LITERAL_MOVE_DESTINATION, true);
                return result;
            }
        }
        String slot = switch (intentId) {
            case "folder_create", "folder_create_then_upload" -> "new_folder_name";
            case "node_move" -> "target_folder";
            default -> "";
        };
        if (slot.isEmpty() || !(entities.get(slot) instanceof String surface)) {
            return entities;
        }
        String name = TextSupport.unwrapNodeNameFromMessage(message, surface);
        if (name.equals(surface)) {
            return entities;
        }
        Map<String, Object> result = new LinkedHashMap<>(entities);
        result.put(slot, name);
        return result;
    }

    private ActionDraft actionDraft(Object value, IntentRouter.IntentDefinition intent, Map<String, Object> entities) {
        Map<String, Object> draft = objectMap(value);
        String type = normalizeActionType(intent.actionType());
        Map<String, Object> parameters = new LinkedHashMap<>(entities);
        parameters.putAll(sanitizeSlotMap(objectMap(draft.get("parameters")), intent.allowedSlots()));
        return new ActionDraft(type, parameters, !"none".equals(type));
    }

    private ActionDraft fallbackActionDraft(IntentRouter.IntentDefinition intent, Map<String, Object> entities) {
        String type = normalizeActionType(intent.actionType());
        return new ActionDraft(
                type,
                new LinkedHashMap<>(entities),
                !"none".equals(type)
        );
    }

    private Map<String, Object> sanitizeSlotMap(Map<String, Object> source, List<String> allowedSlots) {
        if (source.isEmpty()) {
            return Map.of();
        }

        List<String> allowed = allowedSlots == null ? List.of() : allowedSlots;
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            String normalizedKey = intentRouter.normalizeSlotId(key);
            if (normalizedKey.isBlank()
                    || !allowed.contains(normalizedKey)
                    || intentRouter.isForbiddenActionParameterKey(normalizedKey)) {
                return;
            }

            Object sanitized = sanitizeParameterValue(value);
            if (hasParameterValue(sanitized)) {
                result.put(normalizedKey, sanitized);
            }
        });
        return result;
    }

    private Object sanitizeParameterValue(Object value) {
        if (value instanceof Map<?, ?> mapValue) {
            Map<String, Object> result = new LinkedHashMap<>();
            mapValue.forEach((key, item) -> {
                String normalizedKey = String.valueOf(key).trim();
                if (normalizedKey.isBlank() || intentRouter.isForbiddenActionParameterKey(normalizedKey)) {
                    return;
                }
                Object sanitized = sanitizeParameterValue(item);
                if (hasParameterValue(sanitized)) {
                    result.put(normalizedKey, sanitized);
                }
            });
            return result;
        }

        if (value instanceof List<?> listValue) {
            return listValue.stream()
                    .map(this::sanitizeParameterValue)
                    .filter(this::hasParameterValue)
                    .toList();
        }

        if (value instanceof Number || value instanceof Boolean) {
            return value;
        }

        return value == null ? "" : String.valueOf(value).trim();
    }

    private boolean hasParameterValue(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof String stringValue) {
            return !stringValue.isBlank();
        }
        if (value instanceof Map<?, ?> mapValue) {
            return !mapValue.isEmpty();
        }
        if (value instanceof List<?> listValue) {
            return !listValue.isEmpty();
        }
        return true;
    }

    private List<String> normalizeAllowedSlots(List<String> slots, List<String> allowedSlots) {
        return slots.stream()
                .map(intentRouter::normalizeSlotId)
                .filter(slot -> !slot.isBlank())
                .filter(slot -> allowedSlots.contains(slot))
                .distinct()
                .toList();
    }

    private String normalizeNextAction(
            IntentRouter.IntentDefinition intent,
            List<String> missingSlots
    ) {
        if ("fallback".equals(intent.id()) || !missingSlots.isEmpty()) {
            return "ask_clarification";
        }

        String configuredNextAction = intent.nextAction();
        if (intentRouter.isAllowedNextAction(configuredNextAction)
                && !"ask_clarification".equals(configuredNextAction)
                && !"wait_for_user_confirmation".equals(configuredNextAction)) {
            return configuredNextAction;
        }

        return "none".equals(intent.actionType()) ? "respond_only" : "wait_for_backend_binding";
    }

    private String normalizeRisk(String risk) {
        return intentRouter.isAllowedRisk(risk) ? risk : "none";
    }

    private String normalizeActionType(String actionType) {
        String normalized = actionType == null || actionType.isBlank() ? "none" : actionType;
        return intentRouter.isAllowedActionType(normalized) ? normalized : "none";
    }

    private double confidence(Map<String, Object> payload) {
        double value = doubleValue(payload, "confidence", 0.0);
        if (value < 0.0) {
            return 0.0;
        }
        return Math.min(value, 1.0);
    }

    private String assistantText(
            String message,
            Map<String, Object> payload,
            IntentRouter.IntentDefinition intent,
            String nextAction,
            List<String> missingSlots,
        List<String> modelMissingSlots
    ) {
        RenderedResponseTemplate rendered = renderTemplate(intent.id(), intent.name(), nextAction, missingSlots);
        String modelText = stringValue(payload, "assistant_text", "");
        boolean slotsCompatible = "fallback".equals(intent.id()) || sameSlots(modelMissingSlots, missingSlots);
        boolean safeModelText = !modelText.isBlank()
                && slotsCompatible
                && isSafeAssistantText(modelText, intent)
                && responsePolicy.evaluate(message, modelText, intent.id(), intent.actionType(), nextAction).allowed();
        if (safeModelText) {
            return modelText;
        }
        return rendered.message();
    }

    private String templateText(
            String message,
            IntentRouter.IntentDefinition intent,
            String nextAction,
            List<String> missingSlots
    ) {
        RenderedResponseTemplate rendered = renderTemplate(intent.id(), intent.name(), nextAction, missingSlots);
        return rendered.message();
    }

    private String rebuiltAssistantText(
            IntentRecognitionResponse baseResponse,
            IntentRouter.IntentDefinition intent,
            String nextAction,
            List<String> missingSlots
    ) {
        boolean sameIntent = intent.id().equals(baseResponse.intentId());
        boolean sameMissingSlots = sameSlots(baseResponse.missingSlots(), missingSlots);
        if (sameIntent
                && sameMissingSlots
                && isSafeAssistantText(baseResponse.assistantText(), intent)) {
            return baseResponse.assistantText();
        }
        return templateText(baseResponse.message(), intent, nextAction, missingSlots);
    }

    private String flowStateAssistantText(
            IntentRecognitionResponse response,
            IntentRouter.IntentDefinition intent,
            String nextAction
    ) {
        if ("deepseek".equalsIgnoreCase(response.provider())
                && isSafeAssistantText(response.assistantText(), intent)) {
            return response.assistantText();
        }
        return templateText(response.message(), intent, nextAction, response.missingSlots());
    }

    private boolean sameSlots(List<String> left, List<String> right) {
        return new LinkedHashSet<>(left).equals(new LinkedHashSet<>(right));
    }

    private boolean isSafeAssistantText(String text, IntentRouter.IntentDefinition intent) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String trimmed = text.trim();
        if (trimmed.length() > 600) {
            return false;
        }
        if (trimmed.matches("^安安[，,:：].*")) {
            return false;
        }
        if (TextSupport.containsAny(trimmed, List.of(
                "识别为",
                "next_action",
                "action_draft",
                "backendActionDraft",
                "ActionPlan",
                "JSON",
                "nodeId",
                "fileId",
                "folderId",
                "ownerId",
                "storagePath",
                "objectKey",
                "cosKey",
                "/api/"
        ))) {
            return false;
        }
        return !containsExecutionClaim(trimmed, intent.actionType());
    }

    private IntentRecognitionResponse preservePolicyCompliantModelText(
            String message,
            IntentRecognitionResponse localResponse,
            IntentRecognitionResponse modelResponse
    ) {
        String modelText = modelResponse == null ? "" : modelResponse.assistantText();
        IntentRouter.IntentDefinition intent = validIntent(localResponse.intentId());
        if (!isSafeAssistantText(modelText, intent) || !hasCompatibleGrounding(localResponse, modelResponse)) {
            return localResponse;
        }
        AssistantResponsePolicy.PolicyDecision policy = responsePolicy.evaluate(
                message,
                modelText,
                intent.id(),
                intent.actionType(),
                localResponse.nextAction()
        );
        return policy.allowed() ? localResponse.withAssistantText(modelText) : localResponse;
    }

    private boolean hasCompatibleGrounding(
            IntentRecognitionResponse localResponse,
            IntentRecognitionResponse modelResponse
    ) {
        for (String slot : localResponse.requiredSlots()) {
            String localValue = normalizedGroundingValue(localResponse.entities().get(slot));
            String modelValue = normalizedGroundingValue(modelResponse.entities().get(slot));
            if (!localValue.isBlank() && !localValue.equals(modelValue)) {
                return false;
            }
        }
        return true;
    }

    private String normalizedGroundingValue(Object value) {
        return value == null
                ? ""
                : String.valueOf(value).trim().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", "");
    }

    private IntentRecognitionResponse enforceResponsePolicy(
            String message,
            IntentRecognitionResponse response
    ) {
        IntentRouter.IntentDefinition intent = validIntent(response.intentId());
        AssistantResponsePolicy.PolicyDecision policy = responsePolicy.evaluate(
                message,
                response.assistantText(),
                intent.id(),
                intent.actionType(),
                response.nextAction()
        );
        if (policy.allowed()) {
            return response;
        }
        String fallback = policy.fallbackMessage().isBlank()
                ? templateText(message, intent, response.nextAction(), response.missingSlots())
                : policy.fallbackMessage();
        return response.withAssistantText(fallback);
    }

    private boolean containsExecutionClaim(String text, String actionType) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String normalized = TextSupport.normalizeText(text);
        List<String> completedClaims = List.of(
                "已删除",
                "已经删除",
                "删除完成",
                "删掉了",
                "删好了",
                "已移入回收站",
                "已经移入回收站",
                "已移动",
                "已经移动",
                "移动完成",
                "已重命名",
                "已经重命名",
                "重命名完成",
                "已改名",
                "已经改名",
                "已分享",
                "已经分享",
                "分享完成",
                "已生成分享链接",
                "已经生成分享链接",
                "已上传",
                "已经上传",
                "上传完成",
                "已创建文件夹",
                "已经创建文件夹",
                "创建完成"
        );
        if (TextSupport.containsAny(normalized, completedClaims)) {
            return true;
        }
        String safeActionType = actionType == null ? "" : actionType;
        return !"none".equals(safeActionType)
                && TextSupport.containsAny(normalized, List.of("已经帮你", "已帮你", "处理好了", "操作完成"));
    }

    private String clarificationQuestion(IntentRouter.IntentDefinition intent, List<String> missingSlots) {
        if ("fallback".equals(intent.id())) {
            return "";
        }
        if (missingSlots.isEmpty()) {
            return "";
        }
        if (intent.clarificationQuestion() != null && !intent.clarificationQuestion().isBlank()) {
            return intent.clarificationQuestion();
        }
        List<String> clarifications = missingSlots.stream()
                .map(intentRouter::slotClarification)
                .filter(item -> item != null && !item.isBlank())
                .toList();
        if (!clarifications.isEmpty()) {
            return String.join(" ", clarifications);
        }
        return "请补充：" + missingSlotLabels(missingSlots);
    }

    private RenderedResponseTemplate renderTemplate(String intentId, String intentName, String nextAction, List<String> missingSlots) {
        String condition = nextAction == null || nextAction.isBlank() ? "*" : nextAction;
        ResponseTemplate template = responseTemplates.stream()
                .filter(item -> item.matches(intentId, condition))
                .findFirst()
                .orElse(responseTemplates.getLast());
        Map<String, String> values = new LinkedHashMap<>(personaPlaceholders);
        values.put("intent_name", intentName);
        values.put("next_action", nextAction);
        values.put("missing_slots_text", missingSlots.isEmpty() ? "无" : missingSlotLabels(missingSlots));
        return new RenderedResponseTemplate(
                TextSupport.safeFormat(template.messageTemplate(), values),
                template.preferTemplate()
        );
    }

    private String missingSlotLabels(List<String> missingSlots) {
        return missingSlots.stream()
                .map(intentRouter::slotLabel)
                .toList()
                .stream()
                .collect(java.util.stream.Collectors.joining("、"));
    }

    private List<ResponseTemplate> loadResponseTemplates(RagConfigLoader configLoader) {
        List<Map<String, String>> rows = configLoader.loadCsv("rag/conversation/response_templates.csv");
        List<ResponseTemplate> templates = new ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            Map<String, String> row = rows.get(index);
            if (row.getOrDefault("template_id", "").isBlank()) {
                continue;
            }
            templates.add(new ResponseTemplate(
                    row.get("template_id"),
                    parseBool(row.getOrDefault("enabled", "true")),
                    parseInt(row.get("priority")),
                    row.getOrDefault("intent_id", "*"),
                    row.getOrDefault("message_template", ""),
                    row.getOrDefault("next_action", "*"),
                    parseBool(row.getOrDefault("prefer_template", "false")),
                    index + 2
            ));
        }
        templates.sort(Comparator.comparingInt(ResponseTemplate::priority).reversed().thenComparingInt(ResponseTemplate::rowNumber));
        return List.copyOf(templates);
    }

    private Map<String, String> loadPersonaPlaceholders(RagConfigLoader configLoader) {
        JsonNode persona = configLoader.loadJson("rag/conversation/persona.json");
        Map<String, String> values = new LinkedHashMap<>();
        values.put("persona_id", persona.path("id").asText("anan"));
        values.put("persona_name", persona.path("displayName").asText("安安"));
        values.put("persona_role", persona.path("role").asText("Alicia 云盘的文件管家"));
        values.put("persona_tone", persona.path("tone").asText(""));
        values.put("persona_identity", persona.path("identitySummary").asText(""));
        values.put("persona_capability_examples_reply", persona.path("capabilityExamplesReply").asText(""));
        values.put("persona_acknowledgement_reply", persona.path("acknowledgementReply").asText(""));
        values.put("persona_user_identity_reply", persona.path("userIdentityReply").asText(""));
        values.put("persona_social_reply", persona.path("socialReply").asText(""));
        values.put("persona_chat_reply", persona.path("chatReply").asText(""));
        values.put("persona_bored_reply", persona.path("boredReply").asText(""));
        values.put("persona_writing_help_reply", persona.path("writingHelpReply").asText(""));
        values.put("persona_external_resource_reply", persona.path("externalResourceReply").asText(""));
        values.put("persona_errand_unsupported_reply", persona.path("errandUnsupportedReply").asText(""));
        values.put("persona_product_info_reply", persona.path("productInfoReply").asText(""));
        values.put("persona_product_reason_reply", persona.path("productReasonReply").asText(""));
        values.put("persona_execution_explanation_reply", persona.path("executionExplanationReply").asText(""));
        values.put("persona_product_feedback_reply", persona.path("productFeedbackReply").asText(""));
        return Map.copyOf(values);
    }

    private String stringValue(Map<String, Object> payload, String key, String defaultValue) {
        Object value = payload.get(key);
        return value == null || String.valueOf(value).isBlank() ? defaultValue : String.valueOf(value);
    }

    private double doubleValue(Map<String, Object> payload, String key, double defaultValue) {
        Object value = payload.get(key);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null || String.valueOf(value).isBlank()) {
            return defaultValue;
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return defaultValue;
        }
    }

    private boolean parseBool(String value) {
        return value != null && List.of("1", "true", "yes", "y").contains(value.trim().toLowerCase());
    }

    private int parseInt(String value) {
        return value == null || value.isBlank() ? 0 : Integer.parseInt(value.trim());
    }

    private String safetyReason(String actionType, String risk) {
        if ("none".equals(actionType) || "search".equals(actionType)) {
            return "当前只输出意图模板，不执行真实文件操作。";
        }
        return "真实文件操作必须交给后端权限校验和用户确认流程，RAG 不直接执行。风险等级：" + risk;
    }

    private record ResponseTemplate(
            String templateId,
            boolean enabled,
            int priority,
            String intentId,
            String messageTemplate,
            String nextAction,
            boolean preferTemplate,
            int rowNumber
    ) {
        boolean matches(String actualIntentId, String actualNextAction) {
            return enabled
                    && ("*".equals(intentId) || intentId.equals(actualIntentId))
                    && ("*".equals(nextAction) || nextAction.equals(actualNextAction));
        }
    }

    private record RenderedResponseTemplate(
            String message,
            boolean preferTemplate
    ) {
    }
}
