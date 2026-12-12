package com.alicia.cloudstorage.rag.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AssistantConversationServiceTest {

    private AssistantConversationService conversationService;
    private RagConfigLoader configLoader;
    private IntentRouter intentRouter;
    private IntentRecognitionService intentRecognitionService;

    @Test
    void confirmationCannotLetTheModelReplaceAnUnselectedRenameSource() {
        String requested = "雾灯  账样.pdf";
        String similar = "雾灯 账样.pdf";
        String newName = "雾灯跟进.pdf";
        String unfamiliarConfirmation = "嗯哼照办";
        List<String> confirmations = List.of(
                "好的，确认。", "确认", "嗯，确认吧。", "好，那就确认。", "请确认并执行。", "Yes, confirm it.", "好的。");
        var candidate = new CandidateItem(299305L, null, similar, "FILE", 0L, "pdf", "", "");
        var modelCalls = new AtomicInteger();
        IntentModelClient model = message -> {
            if (!confirmations.contains(message) && !unfamiliarConfirmation.equals(message)) {
                return Optional.empty();
            }
            modelCalls.incrementAndGet();
            return Optional.of(new IntentModelClient.ModelIntentResult(
                    "deepseek", "deepseek-v4-flash", "test", "intent_recognition_v1",
                    Map.of("intent_id", "file_rename", "confidence", 0.98,
                            "entities", Map.of("target_name", similar, "new_name", newName),
                            "semantic_frame", Map.of(
                                    "schema_version", "semantic_frame_v2", "operation", "RENAME", "relation", "NEW_TASK",
                                    "query", Map.of("mode", "NAME_EXACT", "result_type", "FILE", "name_surface", similar)))
            ));
        };
        var service = conversationServiceWith(
                request -> requested.equals(request.query())
                        ? new CandidateBindingResult("multiple_candidates", "test", requested, "FILE",
                                List.of(candidate), "请选择要改名的文件。")
                        : new CandidateBindingResult("single_candidate", "test", request.query(), "FILE",
                                List.of(candidate), "找到一个精确匹配。"),
                request -> CollectionPreviewResult.skipped("not_requested", ""),
                new IntentRecognitionService(model, intentRouter, configLoader));

        var pending = service.plan(new AssistantPlanRequest(
                "把『" + requested + "』改为『" + newName + "』。", ""), "Bearer test");
        assertThat(pending.nextAction()).isEqualTo("wait_for_candidate_selection");
        assertThat(pending.actionPlan().steps()).isEmpty();

        for (String confirmation : confirmations) {
            assertRenameSourcePending(service.plan(new AssistantPlanRequest(
                    confirmation, pending.conversation().conversationId()), "Bearer test"), candidate);
        }
        assertThat(modelCalls).hasValue(0);
        assertRenameSourcePending(service.plan(new AssistantPlanRequest(
                unfamiliarConfirmation, pending.conversation().conversationId()), "Bearer test"), candidate);
        assertThat(modelCalls).hasValue(1);

        var selected = service.plan(new AssistantPlanRequest("第一个", pending.conversation().conversationId()), "Bearer test");
        assertThat(selected.candidateBinding().selectedCandidate()).isEqualTo(candidate);
        assertThat(selected.actionPlan().steps()).singleElement().satisfies(step -> {
            assertThat(step.action()).isEqualTo("node.rename");
            assertThat(step.params()).containsExactlyInAnyOrderEntriesOf(Map.of("nodeId", 299305L, "name", newName));
        });
    }

    private static void assertRenameSourcePending(IntentRecognitionResponse response, CandidateItem candidate) {
        assertThat(response.nextAction()).isEqualTo("wait_for_candidate_selection");
        assertThat(response.candidateBinding().selectedCandidate()).isNull();
        assertThat(response.candidateBinding().candidates()).containsExactly(candidate);
        assertThat(response.actionPlan().steps()).isEmpty();
        assertThat(response.assistantText()).contains("请选择");
        assertThat(response.interaction().stage()).isEqualTo("NEED_CANDIDATE_SELECTION");
        assertThat(response.executionReference()).isNull();
    }

    @Test
    void withdrawalAndNegationClearDraftsAndCannotBeResumedByVagueConfirmation() {
        var plan = conversationService.plan(new AssistantPlanRequest("把《钩码记录.pdf》改成《钩码交卷.pdf》。", ""));
        assertThat(plan.actionDraft().type()).isEqualTo("rename");
        var cancelled = conversationService.plan(new AssistantPlanRequest(
                "先撤回刚才要改名的事，我们保持原名。", plan.conversation().conversationId()));
        assertThat(cancelled.intentId()).isEqualTo("assistant_acknowledgement");
        assertThat(cancelled.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertNoMutationPlan(cancelled);

        var stale = conversationService.plan(new AssistantPlanRequest(
                "那就照刚才的执行。", cancelled.conversation().conversationId()));
        assertThat(stale.nextAction()).isEqualTo("ask_clarification");
        assertThat(stale.semanticFrame().operation()).isEqualTo("UNKNOWN");
        assertNoMutationPlan(stale);

        var negated = conversationService.plan(new AssistantPlanRequest(
                "《钩码记录.pdf》别挪也别重命名，保持原样。", ""));
        assertThat(negated.nextAction()).isEqualTo("respond_only");
        assertNoMutationPlan(negated);
    }

    @ParameterizedTest
    @ValueSource(strings = {"就取名「桥面收样」。", "就叫『桥面收样』。"})
    void clarificationOmitsDraftUntilADeferredNameIsProvided(String namingReply) {
        var pending = conversationService.plan(new AssistantPlanRequest(
                "先在当前这一层新建个文件夹，名字下一句发。", ""));
        assertThat(pending.missingSlots()).containsExactly("new_folder_name");
        assertThat(pending.nextAction()).isEqualTo("ask_clarification");
        assertNoMutationPlan(pending);

        var premature = conversationService.plan(new AssistantPlanRequest("确认", pending.conversation().conversationId()));
        assertThat(premature.missingSlots()).containsExactly("new_folder_name");
        assertThat(premature.nextAction()).isEqualTo("ask_clarification");
        assertNoMutationPlan(premature);

        var completed = conversationService.plan(new AssistantPlanRequest(
                namingReply, premature.conversation().conversationId()));
        assertThat(completed.entities()).containsEntry("new_folder_name", "桥面收样");
        assertThat(completed.actionDraft().parameters()).containsEntry("new_folder_name", "桥面收样");
        assertThat(completed.actionDraft().type()).isEqualTo("folder.create");
        assertThat(completed.nextAction()).isEqualTo("wait_for_user_confirmation");
        var cancelled = conversationService.plan(new AssistantPlanRequest(
                "算了，这个建目录的要求作废。", completed.conversation().conversationId()));
        assertThat(cancelled.intentId()).isEqualTo("assistant_acknowledgement");
        assertThat(cancelled.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertNoMutationPlan(cancelled);

        var rename = conversationService.plan(new AssistantPlanRequest("我要给《钩码记录.pdf》改名，新名字还没说。", ""));
        assertThat(rename.missingSlots()).contains("new_name");
        assertNoMutationPlan(rename);
    }

    @Test
    void deferredSubdirectoryNameRejectsModelGuessAndAcceptsLiteralFollowUp() {
        IntentModelClient model = message -> Optional.of(new IntentModelClient.ModelIntentResult(
                "deepseek", "deepseek-v4-flash", "test", "intent_recognition_v1",
                Map.of("intent_id", "folder_create", "confidence", 0.98,
                        "entities", Map.of("new_folder_name", "子"))));
        var service = conversationServiceWith(
                request -> CandidateBindingResult.skipped("test_skipped", "测试环境不查询真实候选。"),
                request -> CollectionPreviewResult.skipped("not_requested", "测试环境不执行集合预览。"),
                new IntentRecognitionService(model, intentRouter, configLoader));
        var pending = service.plan(new AssistantPlanRequest("请在这一层建个子目录，一会儿再补名字。", ""));
        assertThat(pending.intentId()).isEqualTo("folder_create");
        assertThat(pending.nextAction()).isEqualTo("ask_clarification");
        assertThat(pending.entities()).doesNotContainKey("new_folder_name");
        assertThat(pending.missingSlots()).containsExactly("new_folder_name");
        assertNoMutationPlan(pending);

        var ready = service.plan(new AssistantPlanRequest("目录名用『“色卡  复核册”』。",
                pending.conversation().conversationId()));
        assertThat(ready.entities()).containsEntry("new_folder_name", "“色卡  复核册”");
        assertThat(ready.actionDraft().parameters()).containsEntry("new_folder_name", "“色卡  复核册”");
        assertThat(ready.nextAction()).isEqualTo("wait_for_user_confirmation");

        var unnamed = service.plan(new AssistantPlanRequest("请在这一层建个子目录。", ""));
        assertThat(unnamed.missingSlots()).containsExactly("new_folder_name");
        assertNoMutationPlan(unnamed);
        var explicitlyNamed = service.plan(new AssistantPlanRequest("创建叫「子」的目录。", ""));
        assertThat(explicitlyNamed.actionDraft().parameters()).containsEntry("new_folder_name", "子");
    }

    @Test
    void uploadClarificationKeepsOnlyTheQuotedTargetFolder() {
        IntentModelClient model = message -> Optional.of(new IntentModelClient.ModelIntentResult(
                "deepseek", "deepseek-v4-flash", "test", "intent_recognition_v1",
                Map.of("intent_id", "file_upload", "confidence", 0.98,
                        "entities", Map.of("target_folder", "「墨尺交接」，附件我还没选好"))));
        var service = conversationServiceWith(
                request -> CandidateBindingResult.skipped("test_skipped", "测试环境不查询真实候选。"),
                request -> CollectionPreviewResult.skipped("not_requested", "测试环境不执行集合预览。"),
                new IntentRecognitionService(model, intentRouter, configLoader));
        var pending = service.plan(new AssistantPlanRequest("等我选个附件传进「墨尺交接」，附件我还没选好。", ""));
        assertThat(pending.intentId()).isEqualTo("file_upload");
        assertThat(pending.nextAction()).isEqualTo("ask_clarification");
        assertThat(pending.entities()).containsEntry("target_folder", "墨尺交接");
        assertThat(pending.semanticFrame().scope().folderSurface()).isEqualTo("墨尺交接");
        assertNoMutationPlan(pending);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "请把《回线 原图.pdf》移到", "将《回线 原图.pdf》移动到",
            "《回线 原图.pdf》要搬到", "《回线 原图.pdf》想挪到", "《回线 原图.pdf》要移到"
    })
    void moveClarificationPreservesSourceAndRequiresAnExplicitDestination(String requestPrefix) {
        var pending = conversationService.plan(new AssistantPlanRequest(
                requestPrefix + "「线盘复核」或「转序等待」，我还没定去哪边。", ""));
        assertThat(pending.entities()).containsEntry("target_name", "回线 原图.pdf").doesNotContainKey("target_folder");
        assertThat(pending.missingSlots()).containsExactly("target_folder");
        assertThat(pending.nextAction()).isEqualTo("ask_clarification");
        assertNoMutationPlan(pending);

        var confirmedTooSoon = conversationService.plan(new AssistantPlanRequest(
                "确认", pending.conversation().conversationId()));
        assertThat(confirmedTooSoon.nextAction()).isEqualTo("ask_clarification");
        assertNoMutationPlan(confirmedTooSoon);

        var resolved = conversationService.plan(new AssistantPlanRequest(
                "我选「线盘复核」，就这个目的地。", confirmedTooSoon.conversation().conversationId()));
        assertThat(resolved.entities()).containsEntry("target_name", "回线 原图.pdf")
                .containsEntry("target_folder", "线盘复核")
                .containsEntry(OperationArgumentResolver.LITERAL_MOVE_DESTINATION, true);
        assertThat(resolved.actionDraft().type()).isEqualTo("collection.move_exact");
        assertThat(resolved.actionDraft().parameters()).containsEntry("target_name", "回线 原图.pdf")
                .containsEntry("target_folder", "线盘复核");
        assertThat(resolved.safety().requiresConfirmation()).isTrue();
        assertThat(resolved.executionReference()).isNull();
    }

    @Test
    void postponingAPlanToAskAboutItDoesNotReviveTheDraft() {
        var move = conversationService.plan(new AssistantPlanRequest("把《海图.pdf》改名成《海图修订.pdf》。", ""));
        assertThat(move.actionDraft().type()).isEqualTo("rename");
        var question = conversationService.plan(new AssistantPlanRequest(
                "先别提交。我只问一句，改名以后旁人原来拿到的链接会受影响吗？", move.conversation().conversationId()));
        assertThat(question.intentId()).isEqualTo("assistant_execution_explanation");
        assertThat(question.nextAction()).isEqualTo("respond_only");
        assertNoMutationPlan(question);
    }

    private static void assertNoMutationPlan(IntentRecognitionResponse response) {
        assertThat(response.actionDraft().type()).isEqualTo("none");
        assertThat(response.actionPlan().steps()).isEmpty();
        assertThat(response.backendActionDraft().executableByBackend()).isFalse();
        assertThat(response.executionReference()).isNull();
    }

    @Test
    void explicitMoveCancellationClearsTheDraftBeforeAFollowUpConfirmation() {
        var drafted = conversationService.plan(new AssistantPlanRequest(
                "请把《裁线  旧样.pdf》移到「板角复点」。", ""));
        assertThat(drafted.actionDraft().type()).isEqualTo("collection.move_exact");
        var cancelled = conversationService.plan(new AssistantPlanRequest(
                "刚说的移动先取消，文件留在原位。", drafted.conversation().conversationId()));
        assertThat(cancelled.nextAction()).isEqualTo("respond_only");
        assertThat(cancelled.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertNoMutationPlan(cancelled);

        var stale = conversationService.plan(new AssistantPlanRequest("确认", cancelled.conversation().conversationId()));
        assertThat(stale.nextAction()).isEqualTo("respond_only");
        assertThat(stale.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertNoMutationPlan(stale);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "刚才那条移动撤回，文件留在原位置。|好，就这样确认。",
            "刚才那条移动撤回，文件留在原位置。|确认执行刚才那个。",
            "刚才那条移动撤回，文件留在原位置。|Confirm.",
            "前面那笔挪动收回，校样留在原地。|嗯，确认刚才那条。"
    })
    void confirmingAfterReferencedWithdrawalKeepsTheOperationCancelled(String withdrawal, String confirmation) {
        var drafted = conversationService.plan(new AssistantPlanRequest(
                "请把《折页  东线.pdf》挪到「箱标留样」。", ""));
        assertThat(drafted.actionDraft().type()).isEqualTo("collection.move_exact");
        String id = drafted.conversation().conversationId();
        var cancelled = conversationService.plan(new AssistantPlanRequest(withdrawal, id));
        assertThat(cancelled.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertNoMutationPlan(cancelled);

        var repeated = conversationService.plan(new AssistantPlanRequest(confirmation, id));
        assertThat(repeated.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertThat(repeated.nextAction()).isEqualTo("respond_only");
        assertThat(repeated.entities()).isEmpty();
        assertNoMutationPlan(repeated);
        assertThat(AssistantConversationFocus.next(AssistantConversationFocus.empty(), repeated))
                .isEqualTo(AssistantConversationFocus.empty());
    }

    @Test
    void renamingCanBeDeclinedWhileTheOldDraftIsPending() {
        var drafted = conversationService.plan(new AssistantPlanRequest(
                "把《工艺图  甲版.v2.svg》重命名为《工艺图  乙版.v2.svg》。", ""));
        assertThat(drafted.actionDraft().type()).isEqualTo("rename");
        String id = drafted.conversation().conversationId();
        var cancelled = conversationService.plan(new AssistantPlanRequest("这次不改名字了，沿用原名。", id));
        assertThat(cancelled.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertNoMutationPlan(cancelled);
        assertNoMutationPlan(conversationService.plan(new AssistantPlanRequest("确认。", id)));
    }

    @Test
    void modelCancellationCannotCarryAContradictoryMutationDraft() {
        IntentModelClient model = ignored -> Optional.of(new IntentModelClient.ModelIntentResult(
                "deepseek", "deepseek-v4-flash", "test", "intent_recognition_v1",
                Map.of("intent_id", "node_move", "confidence", 0.98,
                        "entities", Map.of("target_name", "shift.pdf", "target_folder", "Review"),
                        "semantic_frame", Map.of("operation", "MOVE", "relation", "CANCELLATION"))));
        var service = conversationServiceWith(
                request -> CandidateBindingResult.skipped("test_skipped", "测试环境不查询真实候选。"),
                request -> CollectionPreviewResult.skipped("not_requested", "测试环境不执行集合预览。"),
                new IntentRecognitionService(model, intentRouter, configLoader));
        var response = service.plan(new AssistantPlanRequest("I would rather leave it as it was.", ""));
        assertThat(response.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertThat(response.nextAction()).isEqualTo("respond_only");
        assertThat(response.entities()).isEmpty();
        assertNoMutationPlan(response);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "「签收  副本」.PDF|我要给『%s』改名，新名字等下再给你。|新名字是『%s』。",
            "「签收  副本」.PDF|《%s》需要改名，新名字我还没给。|给它换这个名字『%s』。",
            "“红标”  采样稿.pdf|先给『%s』改名，新文件名下一轮再说。|改为『%s』。"
    })
    void deferredRenameRetainsBothLiteralNamesDespiteTruncatedModelArguments(
            String source, String firstMessage, String followUp
    ) {
        String newName = "“签收，  改名为审计”.PDF";
        IntentModelClient model = ignored -> Optional.of(new IntentModelClient.ModelIntentResult(
                "deepseek", "deepseek-v4-flash", "test", "intent_recognition_v1",
                Map.of("intent_id", "file_rename", "confidence", 0.98,
                        "entities", Map.of("target_name", "签收", "new_name", "审计"))));
        var service = conversationServiceWith(new SingleCandidateSearchPort(82602L, source),
                request -> CollectionPreviewResult.skipped("not_requested", "测试环境不执行集合预览。"),
                new IntentRecognitionService(model, intentRouter, configLoader));
        var pending = service.plan(new AssistantPlanRequest(
                firstMessage.formatted(source), ""), "Bearer token");
        assertThat(pending.missingSlots()).containsExactly("new_name");
        assertThat(pending.entities()).containsEntry("target_name", source).doesNotContainKey("new_name");
        assertThat(pending.semanticFrame().query().nameSurface()).isEqualTo(source);
        assertNoMutationPlan(pending);

        var ready = service.plan(new AssistantPlanRequest(
                followUp.formatted(newName), pending.conversation().conversationId()), "Bearer token");
        assertThat(ready.actionDraft().parameters()).containsEntry("target_name", source).containsEntry("new_name", newName);
        assertThat(ready.semanticFrame().query().nameSurface()).isEqualTo(source);
        assertThat(ready.actionPlan().steps()).singleElement()
                .satisfies(step -> assertThat(step.params()).containsEntry("name", newName).containsEntry("nodeId", 82602L));
        assertThat(ready.executionReference()).isNull();
    }

    @Test
    void exactMoveSelectsThePreviousFolderByParentAndKeepsTheSourceFilter() {
        var source = new CandidateItem(261101L, null, "分色  校样.pdf", "FILE", 10L, "pdf", "application/pdf", "");
        var left = new CandidateItem(261122L, 261120L, "收样柜", "FOLDER", 0L, "", "", "")
                .withPath("/资料甲架/收样柜", List.of());
        var right = new CandidateItem(261123L, 261121L, "收样柜", "FOLDER", 0L, "", "", "")
                .withPath("/资料乙架/收样柜", List.of());
        var candidates = new CandidateBindingResult(
                "multiple_candidates", "test", "收样柜", "FOLDER", List.of(left, right), "");
        var preview = new PreviewPort(List.of(source), 1, true);
        var service = conversationServiceWith(request -> candidates, preview);
        var pending = service.plan(new AssistantPlanRequest(
                "把《分色  校样.pdf》移到『收样柜』。", ""), "Bearer scoped-user");
        assertThat(pending.nextAction()).isEqualTo("wait_for_candidate_selection");
        assertThat(pending.actionPlan().bindings().get("targetParent").selectedCandidate()).isNull();

        var selected = service.plan(new AssistantPlanRequest(
                "选『资料乙架』下面的那个『收样柜』。", pending.conversation().conversationId()), "Bearer scoped-user");
        assertThat(selected.nextAction()).isEqualTo("wait_for_user_confirmation");
        assertThat(selected.actionDraft().parameters()).containsEntry("target_name", source.name())
                .containsEntry("target_folder", right.name());
        assertThat(selected.actionPlan().bindings().get("targetParent").selectedCandidate()).isEqualTo(right);
        assertThat(selected.actionPlan().bindings().get("sourceCollection").candidates()).containsExactly(source);
        assertThat(preview.lastRequest.filter()).containsEntry("exactName", source.name()).containsEntry("scope", "all_drive");
        assertThat(selected.actionPlan().steps()).singleElement()
                .satisfies(step -> assertThat(step.params()).containsEntry("parentId", right.nodeId()));
        assertThat(selected.executionReference()).isNull();
        assertThat(selected.backendActionDraft().executableByBackend()).isFalse();

        var selection = new CandidateSelectionService(configLoader);
        assertThat(selection.selectFolderByPath(candidates, "选资料乙架下面那个收样柜").candidateBinding().selectedCandidate())
                .isEqualTo(right);
        var missing = selection.selectFolderByPath(candidates, "选『乙架』下面的『收样柜』").candidateBinding();
        assertThat(missing.selectedCandidate()).isNull();
        assertThat(missing.message()).contains("没有匹配");
        var duplicateParent = left.withPath("/别的库/资料乙架/收样柜", List.of());
        var stillAmbiguous = new CandidateBindingResult(
                "multiple_candidates", "test", "收样柜", "FOLDER", List.of(right, duplicateParent), "");
        var ambiguous = selection.selectFolderByPath(stillAmbiguous, "选『资料乙架』下面的『收样柜』").candidateBinding();
        assertThat(ambiguous.selectedCandidate()).isNull();
        assertThat(ambiguous.message()).contains("仍对应多个同名目录");
    }

    @Test
    void unresolvedSameNamedParentsKeepTheOriginalSourceUntilAFullPathLocksTheDestination() {
        var source = new CandidateItem(291101L, null, "蓝框  夜测.csv", "FILE", 10L, "csv", "text/csv", "");
        var left = new CandidateItem(291134L, 291132L, "归档匣", "FOLDER", 0L, "", "", "")
                .withPath("/总装/Park 二区/归档匣", List.of());
        var right = new CandidateItem(291135L, 291133L, "归档匣", "FOLDER", 0L, "", "", "")
                .withPath("/筛复/Park 二区/归档匣", List.of());
        var candidates = new CandidateBindingResult(
                "multiple_candidates", "test", "归档匣", "FOLDER", List.of(left, right), "");
        var preview = new PreviewPort(List.of(source), 1, true);
        IntentModelClient model = ignored -> Optional.of(new IntentModelClient.ModelIntentResult(
                "deepseek", "deepseek-v4-flash", "test", "intent_recognition_v1",
                Map.of("intent_id", "node_move", "confidence", 0.99, "assistant_text", "已经选定目标目录。",
                        "entities", Map.of("target_name", source.name(), "target_folder", "归档匣",
                                "scope", "named_folder", "source_folder", "Park 二区/归档匣"))));
        var service = conversationServiceWith(request -> candidates, preview,
                new IntentRecognitionService(model, intentRouter, configLoader));
        var pending = service.plan(new AssistantPlanRequest("请把《蓝框  夜测.csv》移到『归档匣』。", ""), "Bearer scoped-user");
        String id = pending.conversation().conversationId();
        var ambiguous = service.plan(new AssistantPlanRequest(
                "我选『Park 二区』下面的那个『归档匣』。", id), "Bearer scoped-user");
        assertThat(ambiguous.nextAction()).isEqualTo("wait_for_candidate_selection");
        assertThat(ambiguous.assistantText()).contains("仍对应多个同名目录").doesNotContain("已经选定");
        assertThat(ambiguous.semanticFrame().scope()).isEqualTo(pending.semanticFrame().scope());
        assertThat(ambiguous.actionPlan().bindings().get("targetParent").selectedCandidate()).isNull();
        assertThat(ambiguous.entities()).containsEntry("target_name", source.name()).doesNotContainKey("source_folder");

        var confirmed = service.plan(new AssistantPlanRequest("好的，确认。", id), "Bearer scoped-user");
        assertThat(confirmed.nextAction()).isEqualTo("wait_for_candidate_selection");
        assertThat(confirmed.assistantText()).contains("完整路径").doesNotContain("已经选定");
        assertThat(confirmed.actionPlan().bindings().get("targetParent").selectedCandidate()).isNull();
        assertThat(confirmed.interaction().stage()).isEqualTo("NEED_CANDIDATE_SELECTION");

        var selected = service.plan(new AssistantPlanRequest("/总装/Park 二区/归档匣", id), "Bearer scoped-user");
        assertThat(selected.nextAction()).isEqualTo("wait_for_user_confirmation");
        assertThat(selected.actionPlan().bindings().get("targetParent").selectedCandidate()).isEqualTo(left);
        assertThat(selected.actionPlan().bindings().get("sourceCollection").candidates()).containsExactly(source);
        assertThat(preview.lastRequest.filter()).containsEntry("exactName", source.name()).containsEntry("scope", "all_drive");
        assertThat(selected.executionReference()).isNull();
        assertThat(selected.backendActionDraft().executableByBackend()).isFalse();
    }

    @Test
    void quotedRenameUsesCompleteArgumentNamesInThePlanEvenWhenTheModelTruncatesThem() {
        String source = "偏差  对照稿.pdf";
        String newName = "偏差  最终件.pdf";
        IntentModelClient model = ignored -> Optional.of(new IntentModelClient.ModelIntentResult(
                "deepseek", "deepseek-v4-flash", "test", "intent_recognition_v1",
                Map.of("intent_id", "file_rename", "confidence", 0.98,
                        "entities", Map.of("target_name", "偏差", "new_name", "偏差"))));
        var service = conversationServiceWith(new SingleCandidateSearchPort(82602L, source),
                request -> CollectionPreviewResult.skipped("not_requested", "测试环境不执行集合预览。"),
                new IntentRecognitionService(model, intentRouter, configLoader));
        var response = service.plan(new AssistantPlanRequest(
                "请把《" + source + "》改名为“" + newName + "”。", ""), "Bearer token");

        assertThat(response.entities()).containsEntry("target_name", source).containsEntry("new_name", newName);
        assertThat(response.semanticFrame().query().nameSurface()).isEqualTo(source);
        assertThat(response.actionDraft().parameters()).containsEntry("target_name", source).containsEntry("new_name", newName);
        assertThat(response.actionPlan().steps()).singleElement().satisfies(step -> {
            assertThat(step.action()).isEqualTo("node.rename");
            assertThat(step.params()).containsEntry("name", newName);
        });
        assertThat(response.safety().requiresConfirmation()).isTrue();
        assertThat(response.executionReference()).isNull();
    }

    @Test
    void explicitRenameNeverKeepsTheRejectedDeleteAction() {
        var response = conversationService.plan(new AssistantPlanRequest(
                "不要删除《钩码记录.pdf》，只把它改名为《夹具待验.pdf》。", ""));
        assertThat(response.intentId()).isEqualTo("file_rename");
        assertThat(response.entities()).containsEntry("target_name", "钩码记录.pdf")
                .containsEntry("new_name", "夹具待验.pdf");
        assertThat(response.actionDraft().type()).isEqualTo("rename");
        assertThat(response.safety().requiresConfirmation()).isTrue();
        assertThat(response.actionPlan().steps()).noneMatch(step -> step.action().contains("trash"));
        assertThat(response.executionReference()).isNull();
    }

    @Test
    void folderDraftRemovesOnlyTheNamesOuterDelimiters() {
        var response = conversationService.plan(new AssistantPlanRequest(
                "在当前目录创建文件夹，名称是「移交留档」。", ""));
        assertThat(response.entities()).containsEntry("new_folder_name", "移交留档");
        assertThat(response.actionDraft().parameters()).containsEntry("new_folder_name", "移交留档");
        assertThat(response.actionPlan().steps()).singleElement()
                .satisfies(step -> assertThat(step.params()).containsEntry("folderName", "移交留档"));

        var nested = conversationService.plan(new AssistantPlanRequest(
                "在当前目录创建文件夹，名称是『「移交」』。", ""));
        assertThat(nested.entities()).containsEntry("new_folder_name", "「移交」");
        assertThat(nested.actionDraft().parameters()).containsEntry("new_folder_name", "「移交」");

        var spaced = conversationService.plan(new AssistantPlanRequest(
                "创建一个文件夹，名称是「样册 整理」。", ""));
        assertThat(spaced.entities()).containsEntry("new_folder_name", "样册 整理");
        assertThat(spaced.actionDraft().parameters()).containsEntry("new_folder_name", "样册 整理");

        var literalCommand = conversationService.plan(new AssistantPlanRequest(
                "在这一层新建一个名称叫「先别挪动  监签」的文件夹。", ""));
        assertThat(literalCommand.actionDraft().parameters()).containsEntry("new_folder_name", "先别挪动  监签");
        assertThat(literalCommand.nextAction()).isEqualTo("wait_for_user_confirmation");
    }

    @ParameterizedTest
    @ValueSource(strings = {"转序等待", "线盘复核", "校样 待复核"})
    void moveDraftAndParentBindingUseTheUnquotedFolderName(String folder) {
        var service = conversationServiceWith(request -> new CandidateBindingResult(
                "single_candidate", "test", request.query(), "FOLDER",
                List.of(new CandidateItem(501L, null, folder, "FOLDER", 0L, "", "", "")), ""));
        var response = service.plan(new AssistantPlanRequest(
                "请把《回线原图.pdf》移到「" + folder + "」。", ""), "Bearer test");
        assertThat(response.entities()).containsEntry("target_name", "回线原图.pdf")
                .containsEntry("target_folder", folder);
        assertThat(response.actionDraft().parameters()).containsEntry("target_folder", folder);
        assertThat(response.actionPlan().bindings().get("targetParent").query()).isEqualTo(folder);
    }

    @Test
    void aNameTruncatedAtWhitespaceMustHaveOneGroundedCompletion() {
        assertThat(TextSupport.unwrapNodeNameFromMessage("移动到『校样 待复核』。", "『校样"))
                .isEqualTo("校样 待复核");
        assertThat(TextSupport.unwrapNodeNameFromMessage("看看「样册 甲」与「样册 乙」。", "「样册"))
                .isEmpty();
    }

    @Test
    void colloquialRenameNegationClearsThePlanWithoutAskingAgain() {
        var plan = conversationService.plan(new AssistantPlanRequest(
                "把《钩码记录.pdf》改成《钩码校对.pdf》。", ""));
        assertThat(plan.actionDraft().type()).isEqualTo("rename");

        var response = conversationService.plan(new AssistantPlanRequest(
                "钩码记录.pdf先别换名字，原名照旧。", plan.conversation().conversationId()));
        assertThat(response.provider()).isEqualTo("local_fallback");
        assertThat(response.fallbackReason()).isEqualTo("non_executable_guard:negated_operation");
        assertThat(response.intentId()).isEqualTo("assistant_acknowledgement");
        assertThat(response.nextAction()).isEqualTo("respond_only");
        assertThat(response.conversation().hasPendingAction()).isFalse();
        assertNoMutationPlan(response);
    }

    @Test
    void destinationChoiceKeepsAskingForTheMissingSource() {
        var pending = conversationService.plan(new AssistantPlanRequest(
                "把那个移到「线盘复核」或者「转序等待」，我还没定。", ""));
        assertThat(pending.missingSlots()).containsExactlyInAnyOrder("target_name", "target_folder");
        assertNoMutationPlan(pending);

        var selected = conversationService.plan(new AssistantPlanRequest(
                "选「线盘复核」。", pending.conversation().conversationId()));
        assertThat(selected.intentId()).isEqualTo("node_move");
        assertThat(selected.entities()).containsEntry("target_folder", "线盘复核");
        assertThat(selected.missingSlots()).containsExactly("target_name");
        assertThat(selected.nextAction()).isEqualTo("ask_clarification");
        assertNoMutationPlan(selected);
    }

    @Test
    void sendsTheLiteralClueAndNamedScopeFromRecognitionToCandidateBinding() {
        var requests = new java.util.ArrayList<CandidateSearchRequest>();
        var service = conversationServiceWith(request -> {
            requests.add(request);
            return CandidateBindingResult.skipped("missing_folder_scope", "请核对目录名称或路径。");
        });
        var response = service.plan(new AssistantPlanRequest(
                "在「样品 留存」目录里找文件名称含『复测 A』的文档", ""), "Bearer test");

        assertThat(response.semanticFrame().query().mode()).isEqualTo("NAME_CONTAINS");
        assertThat(response.semanticFrame().scope().type()).isEqualTo("NAMED_FOLDER");
        assertThat(response.nextAction()).isEqualTo("ask_clarification");
        assertThat(response.executionReference()).isNull();
        assertThat(requests).singleElement().satisfies(request -> {
            assertThat(request.query()).isEqualTo("复测 A");
            assertThat(request.queryMode()).isEqualTo("name_contains");
            assertThat(request.scope()).isEqualTo("named_folder");
            assertThat(request.targetFolder()).isEqualTo("样品 留存");
        });
    }

    @Test
    void keepsRootScopeBeforeTheUnquotedFileNamePredicate() {
        var response = conversationService.plan(new AssistantPlanRequest(
                "在云盘根目录里查文件的名字含母版的文档", ""));

        assertThat(response.semanticFrame().query().nameSurface()).isEqualTo("母版");
        assertThat(response.semanticFrame().query().mode()).isEqualTo("NAME_CONTAINS");
        assertThat(response.semanticFrame().scope().type()).isEqualTo("ROOT");
    }

    @BeforeEach
    void setUp() {
        configLoader = new RagConfigLoader(new ObjectMapper());
        intentRouter = new IntentRouter(configLoader, new EntityExtractor(configLoader));
        IntentModelClient unavailableClient = message -> Optional.empty();
        intentRecognitionService = new IntentRecognitionService(
                unavailableClient,
                intentRouter,
                configLoader
        );
        conversationService = conversationServiceWith(request -> CandidateBindingResult.skipped(
                "test_skipped",
                "测试环境不查询真实候选。"
        ));
    }

    private AssistantConversationService conversationServiceWith(CandidateSearchPort candidateSearchPort) {
        return conversationServiceWith(
                candidateSearchPort,
                request -> CollectionPreviewResult.skipped("not_requested", "测试环境不执行集合预览。")
        );
    }

    private AssistantConversationService conversationServiceWith(
            CandidateSearchPort candidateSearchPort,
            CollectionPreviewPort collectionPreviewPort
    ) {
        return conversationServiceWith(candidateSearchPort, collectionPreviewPort, intentRecognitionService);
    }

    private AssistantConversationService conversationServiceWith(
            CandidateSearchPort candidateSearchPort,
            CollectionPreviewPort collectionPreviewPort,
            IntentRecognitionService recognitionService
    ) {
        CandidateBindingService candidateBindingService = new CandidateBindingService(candidateSearchPort, intentRouter, 5);
        ConversationContextResolver contextResolver = new ConversationContextResolver(
                (message, conversation, baseResponse) -> Optional.empty(),
                recognitionService,
                configLoader
        );
        CollectionActionSnapshotStore snapshotStore = new CollectionActionSnapshotStore(30, 1000);
        var collections = new CollectionOperationSelectorResolver();
        var orchestrator = new AssistantSemanticOrchestrator(
                recognitionService,
                intentRouter,
                new CandidateSelectionService(configLoader),
                contextResolver,
                collections,
                new NavigationOperationResolver(configLoader),
                new ExecutableConstraintGuard(),
                configLoader
        );
        return new AssistantConversationService(
                recognitionService,
                orchestrator,
                new AssistantConversationStore(30, 100),
                candidateBindingService,
                new BackendActionDraftService(configLoader, snapshotStore),
                new ActionPlanService(configLoader),
                new CollectionPreviewService(collectionPreviewPort, snapshotStore, 20, 500),
                collections,
                new ScopedCollectionPlanningService(
                        candidateSearchPort,
                        collectionPreviewPort,
                        snapshotStore,
                        20,
                        500
                ),
                configLoader
        );
    }

    @Test
    void recordsContextRecoveryFallbackAndFinalPlanShapeWithoutRetainingMessage() throws Exception {
        var recorder = new RecognitionTraceRecorder(true, configLoader);
        var trace = recorder.start(RecognitionTrace.Route.PLAN);
        var first = conversationService.plan(new AssistantPlanRequest("删除", ""), "Bearer private-token");
        var request = new AssistantPlanRequest("PRIVATE-file-name.pdf", first.conversation().conversationId());
        var response = RecognitionTrace.call(trace, () -> conversationService.plan(request, "Bearer private-token"));
        trace.finish(RecognitionTrace.Outcome.SUCCESS);

        assertThat(response.entities()).containsEntry("target_name", request.message());
        var snapshot = recorder.find(trace.id()).orElseThrow();
        assertThat(snapshot.steps()).anySatisfy(step -> {
            assertThat(step.stage()).isEqualTo(RecognitionTrace.Stage.SESSION);
            assertThat(step.outcome()).isEqualTo(RecognitionTrace.Outcome.RESTORED);
            assertThat(step.context().pendingSlots()).isEqualTo(1);
        }).anySatisfy(step -> {
            assertThat(step.stage()).isEqualTo(RecognitionTrace.Stage.PENDING_INTENT);
            assertThat(step.outcome()).isEqualTo(RecognitionTrace.Outcome.SLOT_FILLED);
            assertThat(step.decision().intent()).isEqualTo("file_delete");
        });
        var stages = snapshot.steps().stream().map(RecognitionTrace.Step::stage).toList();
        assertThat(stages.stream().filter(stage -> stage == RecognitionTrace.Stage.SEMANTIC_DECISION)).hasSize(1);
        assertThat(stages.indexOf(RecognitionTrace.Stage.SEMANTIC_DECISION))
                .isLessThan(stages.indexOf(RecognitionTrace.Stage.CANDIDATE_BINDING));
        assertThat(new ObjectMapper().writeValueAsString(snapshot))
                .doesNotContain(request.message(), first.conversation().conversationId(), "private-token");
    }

    @ParameterizedTest
    @EnumSource(ModelFailure.class)
    void remoteModelFailuresFallBackToAReadOnlyPlan(ModelFailure failure) throws Exception {
        ObjectMapper json = new ObjectMapper();
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch releaseResponse = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                exchange.getRequestBody().readAllBytes();
                if (failure == ModelFailure.HTTP_ERROR) {
                    exchange.sendResponseHeaders(503, -1);
                    return;
                }
                byte[] incompleteJson = {'['};
                exchange.sendResponseHeaders(200, incompleteJson.length);
                if (failure == ModelFailure.TIMED_OUT) {
                    try {
                        releaseResponse.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
                exchange.getResponseBody().write(incompleteJson);
            }
        });
        server.start();
        try {
            RagConfigLoader faultConfig = new RagConfigLoader(json) {
                @Override
                public JsonNode loadJson(String path) {
                    JsonNode config = super.loadJson(path);
                    if ("rag/llm/deepseek.json".equals(path) && config instanceof ObjectNode object) {
                        object.put("base_url", "http://127.0.0.1:" + server.getAddress().getPort());
                        object.put("timeout_seconds", 1);
                    }
                    return config;
                }
            };
            var examples = new PromptSemanticExampleRetriever(new CorpusSemanticExampleRetriever(faultConfig), json,
                    PromptSemanticExampleRetriever.Mode.HYBRID, "", "test-local-model", 350);
            var model = new DeepSeekIntentClient(faultConfig, json, examples, "test-local-api-key");
            var recognition = new IntentRecognitionService(model, intentRouter, faultConfig);
            var service = conversationServiceWith(
                    request -> CandidateBindingResult.skipped("test_skipped", ""),
                    request -> CollectionPreviewResult.skipped("not_requested", ""), recognition);
            var recorder = new RecognitionTraceRecorder(true, faultConfig);
            var trace = recorder.start(RecognitionTrace.Route.PLAN);
            var response = RecognitionTrace.call(trace, () -> service.plan(
                    new AssistantPlanRequest("搜索文件名里带合同的文件", ""), "Bearer test"));
            trace.finish(RecognitionTrace.Outcome.SUCCESS);

            assertThat(calls).hasValue(1);
            assertThat(response.provider()).isEqualTo("local_fallback");
            assertThat(response.intentId()).isEqualTo("file_search");
            assertThat(response.semanticFrame().operation()).isEqualTo("SEARCH");
            assertThat(response.actionDraft().type()).isEqualTo("search");
            assertThat(response.backendActionDraft().executableByBackend()).isFalse();
            assertThat(response.executionReference()).isNull();
            assertThat(recorder.find(trace.id()).orElseThrow().steps()).anySatisfy(step -> {
                assertThat(step.stage()).isEqualTo(RecognitionTrace.Stage.MODEL_CALL);
                assertThat(step.outcome()).isEqualTo(RecognitionTrace.Outcome.valueOf(failure.name()));
            });
        } finally {
            releaseResponse.countDown();
            server.stop(0);
        }
    }

    enum ModelFailure { HTTP_ERROR, INVALID_JSON, TIMED_OUT }

    @Test
    void naturalDirectoryContentQuestionUsesDeterministicListChildrenSemantics() {
        IntentRecognitionResponse response = conversationService.plan(
                new AssistantPlanRequest("项目资料目录里现在都有些什么", "")
        );

        assertThat(response.intentId()).isEqualTo("file_search");
        assertThat(response.semanticFrame().operation()).isEqualTo("LIST_CHILDREN");
        assertThat(response.semanticFrame().scope().type()).isEqualTo("NAMED_FOLDER");
        assertThat(response.actionDraft().type()).isEqualTo("search");
    }

    @Test
    void fillsPendingDeleteTargetFromNextTurn() {
        IntentRecognitionResponse firstTurn = conversationService.plan(new AssistantPlanRequest("删除", ""));

        assertThat(firstTurn.intentId()).isEqualTo("file_delete");
        assertThat(firstTurn.nextAction()).isEqualTo("ask_clarification");
        assertThat(firstTurn.missingSlots()).containsExactly("target_name");
        assertThat(firstTurn.conversation().conversationId()).isNotBlank();
        assertThat(firstTurn.conversation().status()).isEqualTo("waiting_for_clarification");

        IntentRecognitionResponse secondTurn = conversationService.plan(new AssistantPlanRequest(
                "临时截图",
                firstTurn.conversation().conversationId()
        ));

        assertThat(secondTurn.intentId()).isEqualTo("file_delete");
        assertThat(secondTurn.missingSlots()).isEmpty();
        assertThat(secondTurn.nextAction()).isEqualTo("wait_for_backend_binding");
        assertThat(secondTurn.entities()).containsEntry("target_name", "临时截图");
        assertThat(secondTurn.actionDraft().parameters()).containsEntry("target_name", "临时截图");
        assertThat(secondTurn.conversation().conversationId()).isEqualTo(firstTurn.conversation().conversationId());
        assertThat(secondTurn.conversation().turnIndex()).isEqualTo(2);
    }

    @Test
    void createFolderUsesCurrentDirectoryAndExportsConfirmedBackendDraft() {
        AtomicInteger searchCalls = new AtomicInteger();
        AssistantConversationService service = conversationServiceWith(request -> {
            searchCalls.incrementAndGet();
            return CandidateBindingResult.skipped("unexpected_search", "不应搜索新文件夹名称。");
        });
        AssistantClientContext clientContext = new AssistantClientContext(
                501L,
                "根目录/项目资料",
                Map.of(),
                "action_bridge_v2",
                List.of("folder.create")
        );

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "新建一个名为视频文件的文件夹",
                "",
                clientContext
        ));

        assertThat(firstTurn.intentId()).isEqualTo("folder_create");
        assertThat(firstTurn.nextAction()).isEqualTo("wait_for_user_confirmation");
        assertThat(firstTurn.entities()).containsEntry("new_folder_name", "视频文件");
        assertThat(firstTurn.candidateBinding().source()).isEqualTo("virtual:client-current-folder");
        assertThat(firstTurn.candidateBinding().candidates()).singleElement().satisfies(candidate -> {
            assertThat(candidate.nodeId()).isEqualTo(501L);
            assertThat(candidate.path()).isEqualTo("根目录/项目资料");
        });
        assertThat(firstTurn.backendActionDraft().status()).isEqualTo("not_requested");
        assertThat(firstTurn.actionPlan().status()).isEqualTo("review_required");
        assertThat(firstTurn.actionPlan().actionType()).isEqualTo("folder.create");
        assertThat(firstTurn.actionPlan().confirmationLevel()).isEqualTo("final_review");
        ActionPlanStep step = firstTurn.actionPlan().steps().getFirst();
        assertThat(step.action()).isEqualTo("folder.create");
        assertThat(step.params())
                .containsEntry("parentId", 501L)
                .containsEntry("folderName", "视频文件");
        assertThat(step.outputKey()).isEqualTo("createdFolder");
        assertThat(searchCalls).hasValue(0);

        IntentRecognitionResponse confirmed = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId(),
                clientContext
        ));

        assertThat(confirmed.intentId()).isEqualTo("folder_create");
        assertThat(confirmed.nextAction()).isEqualTo("handoff_to_backend");
        assertThat(confirmed.backendActionDraft().status()).isEqualTo("backend_action_ready");
        assertThat(confirmed.backendActionDraft().actionType()).isEqualTo("folder.create");
        assertThat(confirmed.backendActionDraft().method()).isEqualTo("POST");
        assertThat(confirmed.backendActionDraft().path()).isEqualTo("/api/storage/folders");
        assertThat(confirmed.backendActionDraft().body())
                .containsEntry("parentId", 501L)
                .containsEntry("folderName", "视频文件");
        assertThat(confirmed.actionPlan().status()).isEqualTo("ready_to_execute");
        assertThat(confirmed.actionPlan().steps().getFirst().status()).isEqualTo("ready");
        assertThat(searchCalls).hasValue(0);
    }

    @Test
    void explicitCurrentDirectoryFolderCreationDoesNotRequireTargetFolderClarification() {
        AtomicInteger searchCalls = new AtomicInteger();
        AssistantConversationService service = conversationServiceWith(request -> {
            searchCalls.incrementAndGet();
            return CandidateBindingResult.skipped("unexpected_search", "当前目录创建不应查询候选目录。");
        });
        AssistantClientContext clientContext = new AssistantClientContext(
                501L,
                "根目录/项目资料",
                Map.of(),
                "action_bridge_v2",
                List.of("folder.create")
        );

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "请在当前目录创建一个名为 rag-shadow-check-20261013 的文件夹",
                "",
                clientContext
        ));

        assertThat(response.intentId()).isEqualTo("folder_create");
        assertThat(response.missingSlots()).isEmpty();
        assertThat(response.nextAction()).isEqualTo("wait_for_user_confirmation");
        assertThat(response.entities())
                .containsEntry("new_folder_name", "rag-shadow-check-20261013")
                .containsEntry("target_folder", "当前");
        assertThat(response.semanticFrame().operation()).isEqualTo("CREATE_FOLDER");
        assertThat(response.semanticFrame().scope().type()).isEqualTo("CURRENT");
        assertThat(response.candidateBinding().source()).isEqualTo("virtual:client-current-folder");
        assertThat(response.actionPlan().status()).isEqualTo("review_required");
        assertThat(response.actionPlan().steps()).singleElement().satisfies(step -> {
            assertThat(step.action()).isEqualTo("folder.create");
            assertThat(step.params())
                    .containsEntry("parentId", 501L)
                    .containsEntry("folderName", "rag-shadow-check-20261013");
        });
        assertThat(searchCalls).hasValue(0);
    }

    @Test
    void createFolderWithEnglishNamedSyntaxPreservesTheExactFolderName() {
        AssistantConversationService service = conversationServiceWith(request -> {
            throw new AssertionError("Root folder creation must not query a candidate folder.");
        });

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "Create a folder named rag-admin-single-check-20261020-1711",
                "",
                AssistantClientContext.empty()
        ));

        assertThat(response.intentId()).isEqualTo("folder_create");
        assertThat(response.missingSlots()).isEmpty();
        assertThat(response.entities())
                .containsEntry("new_folder_name", "rag-admin-single-check-20261020-1711");
        assertThat(response.actionPlan().status()).isEqualTo("review_required");
        assertThat(response.actionPlan().steps()).singleElement().satisfies(step -> {
            assertThat(step.action()).isEqualTo("folder.create");
            assertThat(step.params())
                    .containsEntry("parentId", null)
                    .containsEntry("folderName", "rag-admin-single-check-20261020-1711");
        });
    }

    @Test
    void createFolderWithPostposedChineseNamePreservesTheExactFolderName() {
        AssistantConversationService service = conversationServiceWith(request -> {
            throw new AssertionError("Root folder creation must not query a candidate folder.");
        });

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "创建一个文件夹，名称是 rag-active-cn-20261021-03",
                "",
                AssistantClientContext.empty()
        ));

        assertThat(response.intentId()).isEqualTo("folder_create");
        assertThat(response.missingSlots()).isEmpty();
        assertThat(response.entities())
                .containsEntry("new_folder_name", "rag-active-cn-20261021-03");
        assertThat(response.actionPlan().status()).isEqualTo("review_required");
        assertThat(response.actionPlan().steps()).singleElement().satisfies(step -> {
            assertThat(step.action()).isEqualTo("folder.create");
            assertThat(step.params())
                    .containsEntry("parentId", null)
                    .containsEntry("folderName", "rag-active-cn-20261021-03");
        });
    }

    @Test
    void createFolderWithEnglishArticleButNoNameRequestsClarification() {
        IntentRecognitionResponse response = conversationService.plan(new AssistantPlanRequest(
                "Create a folder",
                ""
        ));

        assertThat(response.intentId()).isEqualTo("folder_create");
        assertThat(response.entities()).doesNotContainKey("new_folder_name");
        assertThat(response.missingSlots()).containsExactly("new_folder_name");
        assertThat(response.nextAction()).isEqualTo("ask_clarification");
        assertThat(response.actionPlan().status()).isEqualTo("clarification_required");
    }

    @Test
    void createFolderOverridesModelCreateThenUploadGuessAndDoesNotSearchRoot() {
        IntentModelClient overEagerModel = message -> Optional.of(new IntentModelClient.ModelIntentResult(
                "deepseek",
                "deepseek-v4-flash",
                "deepseek_semantic_frame_v2",
                "semantic_frame_v2",
                Map.ofEntries(
                        Map.entry("intent_id", "folder_create_then_upload"),
                        Map.entry("confidence", 0.9)
                )
        ));
        IntentRecognitionService recognitionService = new IntentRecognitionService(
                overEagerModel,
                intentRouter,
                configLoader
        );
        AtomicInteger searchCalls = new AtomicInteger();
        AssistantConversationService service = conversationServiceWith(request -> {
            searchCalls.incrementAndGet();
            return CandidateBindingResult.skipped("unexpected_search", "根目录创建不应查询候选目录。");
        }, request -> CollectionPreviewResult.skipped("not_requested", "测试不执行集合预览。"), recognitionService);
        AssistantClientContext clientContext = new AssistantClientContext(
                null,
                "根目录",
                Map.of(),
                "action_bridge_v2",
                List.of("folder.create")
        );

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "新建文件夹",
                "",
                clientContext
        ));
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "新建名为视频的文件夹",
                firstTurn.conversation().conversationId(),
                clientContext
        ));

        assertThat(firstTurn.intentId()).isEqualTo("folder_create");
        assertThat(firstTurn.missingSlots()).containsExactly("new_folder_name");
        assertThat(firstTurn.assistantText()).contains("文件夹名称");
        assertThat(secondTurn.intentId()).isEqualTo("folder_create");
        assertThat(secondTurn.missingSlots()).isEmpty();
        assertThat(secondTurn.nextAction()).isEqualTo("wait_for_user_confirmation");
        assertThat(secondTurn.entities()).containsEntry("new_folder_name", "视频");
        assertThat(secondTurn.candidateBinding().source()).isEqualTo("virtual:client-current-folder");
        assertThat(secondTurn.candidateBinding().candidates()).singleElement().satisfies(candidate -> {
            assertThat(candidate.nodeId()).isNull();
            assertThat(candidate.path()).isEqualTo("/");
        });
        assertThat(secondTurn.actionPlan().actionType()).isEqualTo("folder.create");
        assertThat(secondTurn.actionPlan().confirmationLevel()).isEqualTo("final_review");
        ActionPlanStep step = secondTurn.actionPlan().steps().getFirst();
        assertThat(step.action()).isEqualTo("folder.create");
        assertThat(step.params())
                .containsEntry("parentId", null)
                .containsEntry("folderName", "视频");
        assertThat(searchCalls).hasValue(0);
    }

    @Test
    void genericMutationNounsDoNotBecomePreviousResultCollections() {
        IntentRecognitionResponse delete = conversationService.plan(new AssistantPlanRequest("删除文件", ""));
        IntentRecognitionResponse move = conversationService.plan(new AssistantPlanRequest("把文件移动到资料", ""));

        assertThat(delete.intentId()).isEqualTo("file_delete");
        assertThat(delete.semanticFrame().query().mode()).isEqualTo("NONE");
        assertThat(delete.semanticFrame().reference().type()).isEqualTo("NONE");
        assertThat(delete.missingSlots()).contains("target_name");
        assertThat(delete.actionDraft().type()).isEqualTo("none");

        assertThat(move.intentId()).isEqualTo("node_move");
        assertThat(move.semanticFrame().query().mode()).isEqualTo("NONE");
        assertThat(move.semanticFrame().reference().type()).isEqualTo("NONE");
        assertThat(move.entities()).containsEntry("target_folder", "资料");
        assertThat(move.missingSlots()).contains("target_name").doesNotContain("target_folder");
        assertThat(move.actionDraft().type()).isEqualTo("none");
    }

    @Test
    void explicitNewIntentDoesNotUsePendingPreviousIntent() {
        IntentRecognitionResponse firstTurn = conversationService.plan(new AssistantPlanRequest("删除", ""));

        IntentRecognitionResponse secondTurn = conversationService.plan(new AssistantPlanRequest(
                "分享合同",
                firstTurn.conversation().conversationId()
        ));

        assertThat(secondTurn.intentId()).isEqualTo("file_share");
        assertThat(secondTurn.safety().risk()).isEqualTo("medium");
        assertThat(secondTurn.actionDraft().type()).isEqualTo("share");
        assertThat(secondTurn.entities()).containsEntry("target_name", "合同");
    }

    @Test
    void unsupportedBatchShareCannotFillPendingAtomicShareTarget() {
        AtomicInteger searchCalls = new AtomicInteger();
        AssistantConversationService service = conversationServiceWith(request -> {
            searchCalls.incrementAndGet();
            return CandidateBindingResult.skipped("test_skipped", "不应执行候选查询。");
        });
        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest("分享文件", ""));

        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "分享根目录下所有文件",
                firstTurn.conversation().conversationId()
        ));

        assertThat(secondTurn.semanticFrame().ambiguities()).contains("batch_share_unsupported");
        assertThat(secondTurn.entities()).doesNotContainKey("target_name");
        assertThat(secondTurn.nextAction()).isEqualTo("ask_clarification");
        assertThat(secondTurn.actionDraft().type()).isEqualTo("none");
        assertThat(secondTurn.candidateBinding().status()).isEqualTo("waiting_for_clarification");
        assertThat(secondTurn.actionPlan().status()).isEqualTo("clarification_required");
        assertThat(secondTurn.interaction().stage()).isEqualTo("NEED_CLARIFICATION");
        assertThat(searchCalls).hasValue(0);
    }

    @Test
    void ambiguousDeleteCannotFillPendingDeleteTarget() {
        AtomicInteger searchCalls = new AtomicInteger();
        AssistantConversationService service = conversationServiceWith(request -> {
            searchCalls.incrementAndGet();
            return CandidateBindingResult.skipped("test_skipped", "不应执行候选查询。");
        });
        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest("删除文件", ""));

        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "删除图片",
                firstTurn.conversation().conversationId()
        ));

        assertThat(secondTurn.semanticFrame().ambiguities()).contains("source_target_required");
        assertThat(secondTurn.entities()).doesNotContainKey("target_name");
        assertThat(secondTurn.nextAction()).isEqualTo("ask_clarification");
        assertThat(secondTurn.actionDraft().type()).isEqualTo("none");
        assertThat(secondTurn.actionPlan().status()).isEqualTo("clarification_required");
        assertThat(searchCalls).hasValue(0);
    }

    @Test
    void unsupportedBatchRenameCannotFillPendingAtomicRenameNewName() {
        IntentRecognitionResponse firstTurn = conversationService.plan(new AssistantPlanRequest(
                "重命名合同.pdf",
                ""
        ));
        IntentRecognitionResponse secondTurn = conversationService.plan(new AssistantPlanRequest(
                "把所有图片统一重命名为归档",
                firstTurn.conversation().conversationId()
        ));

        assertThat(firstTurn.intentId()).isEqualTo("file_rename");
        assertThat(firstTurn.missingSlots()).containsExactly("new_name");
        assertThat(secondTurn.semanticFrame().relation()).isEqualTo("NEW_TASK");
        assertThat(secondTurn.semanticFrame().ambiguities())
                .contains("batch_rename_strategy_unsupported");
        assertThat(secondTurn.entities()).doesNotContainKey("target_name");
        assertThat(secondTurn.actionDraft().type()).isEqualTo("none");
        assertThat(secondTurn.candidateBinding().status()).isEqualTo("waiting_for_clarification");
        assertThat(secondTurn.actionPlan().status()).isEqualTo("clarification_required");
        assertThat(secondTurn.backendActionDraft().status()).isEqualTo("clarification_required");
    }

    @Test
    void slotFillOnlyUpdatesMissingSlotAndPreservesKnownArguments() {
        IntentRecognitionResponse move = conversationService.plan(new AssistantPlanRequest("把文件移动到资料", ""));
        IntentRecognitionResponse moved = conversationService.plan(new AssistantPlanRequest(
                "合同.pdf",
                move.conversation().conversationId()
        ));
        IntentRecognitionResponse rename = conversationService.plan(new AssistantPlanRequest(
                "把文件重命名为报告.pdf",
                ""
        ));
        IntentRecognitionResponse renamed = conversationService.plan(new AssistantPlanRequest(
                "合同.pdf",
                rename.conversation().conversationId()
        ));
        IntentRecognitionResponse moveDestination = conversationService.plan(new AssistantPlanRequest(
                "把合同.pdf移动到",
                ""
        ));
        IntentRecognitionResponse destinationFilled = conversationService.plan(new AssistantPlanRequest(
                "移动到资料",
                moveDestination.conversation().conversationId()
        ));

        assertThat(moved.semanticFrame().relation()).isEqualTo("SLOT_FILL");
        assertThat(moved.entities())
                .containsEntry("target_name", "合同.pdf")
                .containsEntry("target_folder", "资料")
                .doesNotContainKeys("scope", "source_folder");
        assertThat(renamed.semanticFrame().relation()).isEqualTo("SLOT_FILL");
        assertThat(renamed.entities())
                .containsEntry("target_name", "合同.pdf")
                .containsEntry("new_name", "报告.pdf");
        assertThat(destinationFilled.semanticFrame().relation()).isEqualTo("SLOT_FILL");
        assertThat(destinationFilled.entities())
                .containsEntry("target_name", "合同.pdf")
                .containsEntry("target_folder", "资料");
    }

    @Test
    void fullSameIntentCommandCannotFillPendingDestination() {
        IntentRecognitionResponse firstTurn = conversationService.plan(new AssistantPlanRequest(
                "把合同.pdf移动到",
                ""
        ));
        IntentRecognitionResponse secondTurn = conversationService.plan(new AssistantPlanRequest(
                "移动文件夹到资料",
                firstTurn.conversation().conversationId()
        ));

        assertThat(firstTurn.missingSlots()).containsExactly("target_folder");
        assertThat(secondTurn.semanticFrame().relation()).isEqualTo("NEW_TASK");
        assertThat(secondTurn.entities()).doesNotContainEntry("target_name", "合同.pdf");
        assertThat(secondTurn.actionDraft().type()).isEqualTo("none");
    }

    @Test
    void uploadDestinationFragmentContinuesButCloudSourceCommandDoesNot() {
        IntentRecognitionResponse pendingDestination = conversationService.plan(new AssistantPlanRequest(
                "上传文件",
                ""
        ));
        IntentRecognitionResponse destinationFilled = conversationService.plan(new AssistantPlanRequest(
                "上传到资料",
                pendingDestination.conversation().conversationId()
        ));
        IntentRecognitionResponse anotherPendingDestination = conversationService.plan(new AssistantPlanRequest(
                "上传文件",
                ""
        ));
        IntentRecognitionResponse cloudSource = conversationService.plan(new AssistantPlanRequest(
                "把云盘里的合同.pdf上传到资料",
                anotherPendingDestination.conversation().conversationId()
        ));

        assertThat(pendingDestination.missingSlots()).containsExactly("target_folder");
        assertThat(destinationFilled.semanticFrame().relation()).isEqualTo("SLOT_FILL");
        assertThat(destinationFilled.entities()).containsEntry("target_folder", "资料");
        assertThat(cloudSource.semanticFrame().relation()).isEqualTo("NEW_TASK");
        assertThat(cloudSource.semanticFrame().ambiguities())
                .contains("upload_source_must_be_client_input");
        assertThat(cloudSource.actionDraft().type()).isEqualTo("none");
        assertThat(cloudSource.actionPlan().status()).isEqualTo("clarification_required");
        assertThat(cloudSource.backendActionDraft().status()).isEqualTo("clarification_required");
    }

    @Test
    void personaChatRespondsWithoutBackendBinding() {
        IntentRecognitionResponse response = conversationService.plan(new AssistantPlanRequest("你是谁", ""));

        assertThat(response.intentId()).isEqualTo("assistant_identity");
        assertThat(response.nextAction()).isEqualTo("respond_only");
        assertThat(response.conversation().status()).isEqualTo("responded");
        assertThat(response.candidateBinding().status()).isEqualTo("not_requested");
        assertThat(response.backendActionDraft().status()).isEqualTo("not_requested");
        assertThat(response.actionPlan().status()).isEqualTo("completed");
        assertThat(response.actionPlan().actionType()).isEqualTo("none");
        assertThat(response.actionPlan().steps()).isEmpty();
    }

    @Test
    void responseOnlyConversationFollowUpIsNotRewrittenAsFileContext() {
        IntentRecognitionResponse firstTurn = conversationService.plan(new AssistantPlanRequest(
                "Alicia 主要提供哪些功能",
                ""
        ));
        IntentRecognitionResponse secondTurn = conversationService.plan(new AssistantPlanRequest(
                "为什么这些功能值得使用",
                firstTurn.conversation().conversationId()
        ));

        assertThat(firstTurn.intentId()).isEqualTo("assistant_product_info");
        assertThat(secondTurn.intentId()).isEqualTo("assistant_product_reason");
        assertThat(secondTurn.semanticFrame().relation()).isEqualTo("FOLLOW_UP");
        assertThat(secondTurn.semanticFrame().operation()).isEqualTo("RESPOND");
        assertThat(secondTurn.nextAction()).isEqualTo("respond_only");
        assertThat(secondTurn.actionDraft().type()).isEqualTo("none");
        assertThat(secondTurn.candidateBinding().status()).isEqualTo("not_requested");
    }

    @Test
    void contextualCapabilityQuestionOverridesGenericIdentityScopeRule() {
        IntentRecognitionResponse firstTurn = conversationService.plan(new AssistantPlanRequest(
                "你是哪一位助手",
                ""
        ));
        IntentRecognitionResponse secondTurn = conversationService.plan(new AssistantPlanRequest(
                "那你主要能协助我做哪些事情",
                firstTurn.conversation().conversationId()
        ));

        assertThat(firstTurn.intentId()).isEqualTo("assistant_identity");
        assertThat(secondTurn.intentId()).isEqualTo("assistant_capability_examples");
        assertThat(secondTurn.reason()).startsWith("conversation_follow_up_guard:");
        assertThat(secondTurn.semanticFrame().operation()).isEqualTo("RESPOND");
        assertThat(secondTurn.actionDraft().type()).isEqualTo("none");
    }

    @Test
    void fallbackClarificationKeepsMessageOnlyActionPlan() {
        IntentRecognitionResponse response = conversationService.plan(new AssistantPlanRequest("请帮我证明黎曼猜想", ""));

        assertThat(response.intentId()).isEqualTo("fallback");
        assertThat(response.nextAction()).isEqualTo("ask_clarification");
        assertThat(response.actionDraft().type()).isEqualTo("none");
        assertThat(response.actionDraft().needsBackendBinding()).isFalse();
        assertThat(response.candidateBinding().status()).isEqualTo("not_requested");
        assertThat(response.backendActionDraft().status()).isEqualTo("not_requested");
        assertThat(response.actionPlan().status()).isEqualTo("completed");
        assertThat(response.actionPlan().actionType()).isEqualTo("none");
        assertThat(response.actionPlan().steps()).isEmpty();
        assertThat(response.conversation().status()).isEqualTo("waiting_for_clarification");
    }

    @Test
    void capabilityExamplesRespondWithoutBackendBinding() {
        IntentRecognitionResponse response = conversationService.plan(new AssistantPlanRequest("详细举例，看看你的能力项", ""));

        assertThat(response.intentId()).isEqualTo("assistant_capability_examples");
        assertThat(response.nextAction()).isEqualTo("respond_only");
        assertThat(response.candidateBinding().status()).isEqualTo("not_requested");
        assertThat(response.backendActionDraft().status()).isEqualTo("not_requested");
        assertThat(response.actionPlan().status()).isEqualTo("completed");
        assertThat(response.actionPlan().actionType()).isEqualTo("none");
        assertThat(response.assistantText()).contains("比如");
        assertThat(response.conversation().status()).isEqualTo("responded");
    }

    @Test
    void casualAcknowledgementRespondsWithoutBackendBinding() {
        IntentRecognitionResponse response = conversationService.plan(new AssistantPlanRequest("好吧，了解了", ""));

        assertThat(response.intentId()).isEqualTo("assistant_acknowledgement");
        assertThat(response.nextAction()).isEqualTo("respond_only");
        assertThat(response.actionDraft().type()).isEqualTo("none");
        assertThat(response.candidateBinding().status()).isEqualTo("not_requested");
        assertThat(response.backendActionDraft().status()).isEqualTo("not_requested");
        assertThat(response.actionPlan().status()).isEqualTo("completed");
        assertThat(response.conversation().status()).isEqualTo("responded");
    }

    @Test
    void casualAcknowledgementDoesNotConfirmPendingMutation() {
        IntentRecognitionResponse firstTurn = conversationService.plan(new AssistantPlanRequest("删除临时截图", ""));

        IntentRecognitionResponse secondTurn = conversationService.plan(new AssistantPlanRequest(
                "好的",
                firstTurn.conversation().conversationId()
        ));

        assertThat(firstTurn.intentId()).isEqualTo("file_delete");
        assertThat(secondTurn.intentId()).isEqualTo("assistant_acknowledgement");
        assertThat(secondTurn.actionDraft().type()).isEqualTo("none");
        assertThat(secondTurn.backendActionDraft().status()).isEqualTo("not_requested");
        assertThat(secondTurn.safety().requiresConfirmation()).isFalse();
    }

    @Test
    void confirmMessagePreservesPendingActionContext() {
        IntentRecognitionResponse firstTurn = conversationService.plan(new AssistantPlanRequest("删除临时截图", ""));

        assertThat(firstTurn.intentId()).isEqualTo("file_delete");
        assertThat(firstTurn.missingSlots()).isEmpty();

        IntentRecognitionResponse secondTurn = conversationService.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ));

        assertThat(secondTurn.intentId()).isEqualTo("file_delete");
        assertThat(secondTurn.entities()).containsEntry("target_name", "临时截图");
        assertThat(secondTurn.actionDraft().type()).isEqualTo("delete");
        assertThat(secondTurn.nextAction()).isEqualTo("wait_for_backend_binding");
    }

    @Test
    void selectsCandidateOnlyFromPreviousBindingSnapshot() {
        MultipleCandidateSearchPort port = new MultipleCandidateSearchPort();
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest("删除临时截图", ""), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "第二个",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(firstTurn.candidateBinding().status()).isEqualTo("multiple_candidates");
        assertThat(secondTurn.intentId()).isEqualTo("file_delete");
        assertThat(secondTurn.entities()).containsEntry("target_name", "临时截图");
        assertThat(secondTurn.actionDraft().parameters()).doesNotContainKeys("nodeId", "node_id", "fileId", "file_id");
        assertThat(secondTurn.candidateBinding().status()).isEqualTo("selected_candidate");
        assertThat(secondTurn.candidateBinding().selectedIndex()).isEqualTo(2);
        assertThat(secondTurn.candidateBinding().selectedCandidate().nodeId()).isEqualTo(102L);
        assertThat(secondTurn.nextAction()).isEqualTo("wait_for_user_confirmation");
        assertThat(secondTurn.conversation().status()).isEqualTo("waiting_for_user_confirmation");
        assertThat(port.calls).isEqualTo(1);
    }

    @Test
    void outOfRangeCandidateSelectionKeepsPreviousCandidates() {
        MultipleCandidateSearchPort port = new MultipleCandidateSearchPort();
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest("删除临时截图", ""), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "第九个",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(secondTurn.intentId()).isEqualTo("file_delete");
        assertThat(secondTurn.candidateBinding().status()).isEqualTo("candidate_selection_out_of_range");
        assertThat(secondTurn.candidateBinding().candidates()).hasSize(2);
        assertThat(secondTurn.candidateBinding().selectedCandidate()).isNull();
        assertThat(secondTurn.nextAction()).isEqualTo("wait_for_candidate_selection");
        assertThat(secondTurn.conversation().status()).isEqualTo("waiting_for_candidate_selection");
        assertThat(port.calls).isEqualTo(1);
    }

    @Test
    void confirmAfterCandidateSelectionReusesStoredCandidateBinding() {
        MultipleCandidateSearchPort port = new MultipleCandidateSearchPort();
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest("删除临时截图", ""), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "选第2个",
                firstTurn.conversation().conversationId()
        ), "Bearer token");
        IntentRecognitionResponse thirdTurn = service.plan(new AssistantPlanRequest(
                "确认",
                secondTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(thirdTurn.intentId()).isEqualTo("file_delete");
        assertThat(thirdTurn.candidateBinding().status()).isEqualTo("selected_candidate");
        assertThat(thirdTurn.candidateBinding().selectedCandidate().nodeId()).isEqualTo(102L);
        assertThat(thirdTurn.nextAction()).isEqualTo("handoff_to_backend");
        assertThat(thirdTurn.conversation().status()).isEqualTo("backend_action_ready");
        assertThat(thirdTurn.backendActionDraft().status()).isEqualTo("backend_action_ready");
        assertThat(thirdTurn.backendActionDraft().method()).isEqualTo("DELETE");
        assertThat(thirdTurn.backendActionDraft().path()).isEqualTo("/api/storage/nodes/102");
        assertThat(thirdTurn.backendActionDraft().targetCandidate().nodeId()).isEqualTo(102L);
        assertThat(thirdTurn.actionPlan().status()).isEqualTo("ready_to_execute");
        assertThat(thirdTurn.actionPlan().actionType()).isEqualTo("node.trash");
        assertThat(thirdTurn.actionPlan().bindings()).containsKey("targetNode");
        assertThat(thirdTurn.actionPlan().steps()).hasSize(1);
        assertThat(thirdTurn.actionPlan().steps().getFirst().action()).isEqualTo("node.trash");
        assertThat(thirdTurn.actionPlan().steps().getFirst().params()).containsEntry("nodeId", 102L);
        assertThat(port.calls).isEqualTo(1);
    }

    @Test
    void searchResultsAreReadyToShowWithoutCandidateSelection() {
        SearchResultsPort port = new SearchResultsPort();
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest("找合同", ""), "Bearer token");

        assertThat(response.intentId()).isEqualTo("file_search");
        assertThat(response.candidateBinding().status()).isEqualTo("search_results_ready");
        assertThat(response.candidateBinding().candidates()).hasSize(2);
        assertThat(response.nextAction()).isEqualTo("show_search_results");
        assertThat(response.conversation().status()).isEqualTo("search_results_ready");
        assertThat(port.calls).isEqualTo(1);
    }

    @Test
    void answersFollowUpQuestionFromPreviousSingleSearchCandidate() {
        SingleSearchResultPort port = new SingleSearchResultPort(
                new CandidateItem(701L, null, "codex_ui.xml", "FILE", 2048L, "xml", "application/xml", "2026-08-11T13:29:42")
        );
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "帮我找一下名字中有codex的文件",
                ""
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "它是什么格式的文件",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(firstTurn.candidateBinding().status()).isEqualTo("search_results_ready");
        assertThat(secondTurn.intentId()).isEqualTo("assistant_file_context_question");
        assertThat(secondTurn.nextAction()).isEqualTo("respond_only");
        assertThat(secondTurn.assistantText()).contains("codex_ui.xml").contains("XML");
        assertThat(secondTurn.candidateBinding().status()).isEqualTo("not_requested");
        assertThat(secondTurn.conversation().status()).isEqualTo("responded");
        assertThat(port.calls).isEqualTo(1);
    }

    @Test
    void answersLocationFollowUpFromPreviousCandidateWithoutSearchingAgain() {
        SingleSearchResultPort port = new SingleSearchResultPort(
                new CandidateItem(
                        703L,
                        70L,
                        "测试图片.png",
                        "FILE",
                        2048L,
                        "png",
                        "image/png",
                        "2026-08-13T10:00:00",
                        "/文件记录/测试图片.png",
                        List.of()
                )
        );
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(
                new AssistantPlanRequest("查找测试图片", ""),
                "Bearer token"
        );
        IntentRecognitionResponse secondTurn = service.plan(
                new AssistantPlanRequest("这个文件在哪", firstTurn.conversation().conversationId()),
                "Bearer token"
        );

        assertThat(secondTurn.intentId()).isEqualTo("assistant_file_context_question");
        assertThat(secondTurn.semanticFrame().relation()).isEqualTo("FOLLOW_UP");
        assertThat(secondTurn.assistantText()).contains("测试图片.png").contains("/文件记录/测试图片.png");
        assertThat(secondTurn.candidateBinding().status()).isEqualTo("not_requested");
        assertThat(port.calls).isEqualTo(1);
    }

    @Test
    void answersFollowUpQuestionFromOrdinalSearchCandidate() {
        SearchResultsPort port = new SearchResultsPort();
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "帮我找一下合同",
                ""
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "第二个是什么格式",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(firstTurn.candidateBinding().status()).isEqualTo("search_results_ready");
        assertThat(secondTurn.intentId()).isEqualTo("assistant_file_context_question");
        assertThat(secondTurn.nextAction()).isEqualTo("respond_only");
        assertThat(secondTurn.assistantText()).contains("合同扫描件.pdf").contains("PDF");
        assertThat(secondTurn.entities()).containsEntry("target_name", "合同扫描件.pdf");
        assertThat(secondTurn.semanticFrame().reference().candidateId()).isEqualTo(202L);
        assertThat(secondTurn.candidateBinding().status()).isEqualTo("not_requested");
        assertThat(secondTurn.conversation().status()).isEqualTo("responded");

        String conversationId = secondTurn.conversation().conversationId();
        var directory = service.plan(new AssistantPlanRequest("刚才第一个是哪个目录里的？", conversationId), "Bearer token");
        assertThat(directory.nextAction()).isEqualTo("respond_only");
        assertThat(directory.semanticFrame().reference().candidateId()).isEqualTo(201L);
        for (String ordinal : List.of("第4个", "第14个", "第99999999999个")) {
            var outOfRange = service.plan(new AssistantPlanRequest("刚才" + ordinal + "在哪个文件夹？", conversationId),
                    "Bearer token");
            assertThat(outOfRange.nextAction()).isEqualTo("ask_clarification");
            assertThat(outOfRange.semanticFrame().reference().candidateId()).isNull();
            assertThat(outOfRange.candidateBinding().candidates()).isEmpty();
        }
        var location = service.plan(new AssistantPlanRequest("第二个文件在哪里？", conversationId), "Bearer token");
        assertThat(location.nextAction()).isEqualTo("respond_only");
        assertThat(location.semanticFrame().reference().candidateId()).isEqualTo(202L);
        var path = service.plan(new AssistantPlanRequest("第一个文件的路径呢？", conversationId), "Bearer token");
        assertThat(path.semanticFrame().reference().candidateId())
                .as("reference for path reply with provider=%s reason=%s", path.provider(), path.reason())
                .isEqualTo(201L);
        assertThat(port.calls).isEqualTo(1);
    }

    @Test
    void rewritesMutationFollowUpAndReusesPreviousCandidateBinding() {
        SingleSearchResultPort port = new SingleSearchResultPort(
                new CandidateItem(702L, null, "codex_ui.xml", "FILE", 2048L, "xml", "application/xml", "")
        );
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "查找 codex",
                ""
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "把它删了",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(firstTurn.candidateBinding().status()).isEqualTo("search_results_ready");
        assertThat(secondTurn.intentId()).isEqualTo("file_delete");
        assertThat(secondTurn.entities()).containsEntry("target_name", "codex_ui.xml");
        assertThat(secondTurn.candidateBinding().status()).isEqualTo("selected_candidate");
        assertThat(secondTurn.candidateBinding().selectedCandidate().nodeId()).isEqualTo(702L);
        assertThat(secondTurn.nextAction()).isEqualTo("wait_for_user_confirmation");
        assertThat(secondTurn.conversation().status()).isEqualTo("waiting_for_user_confirmation");
        assertThat(port.calls).isEqualTo(1);
    }

    @Test
    void mutationFollowUpPerformsOnlyOneSemanticRecognitionPerTurn() {
        AtomicInteger recognitionCalls = new AtomicInteger();
        IntentModelClient countingUnavailableClient = request -> {
            recognitionCalls.incrementAndGet();
            return Optional.empty();
        };
        IntentRecognitionService countingRecognitionService = new IntentRecognitionService(
                countingUnavailableClient,
                intentRouter,
                configLoader
        );
        SingleSearchResultPort port = new SingleSearchResultPort(
                new CandidateItem(703L, null, "codex_ui.xml", "FILE", 2048L, "xml", "application/xml", "")
        );
        AssistantConversationService service = conversationServiceWith(
                port,
                request -> CollectionPreviewResult.skipped("not_requested", "测试环境不执行集合预览。"),
                countingRecognitionService
        );

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest("查找 codex", ""), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "把它删了",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(secondTurn.intentId()).isEqualTo("file_delete");
        assertThat(secondTurn.candidateBinding().selectedCandidate().nodeId()).isEqualTo(703L);
        assertThat(recognitionCalls).hasValue(2);
    }

    @Test
    void rewritesOrdinalMutationFollowUpAndReusesSelectedCandidateBinding() {
        SearchResultsPort port = new SearchResultsPort();
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "查找合同",
                ""
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "把第二个分享一下",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(firstTurn.candidateBinding().status()).isEqualTo("search_results_ready");
        assertThat(secondTurn.intentId()).isEqualTo("file_share");
        assertThat(secondTurn.entities()).containsEntry("target_name", "合同扫描件.pdf");
        assertThat(secondTurn.candidateBinding().status()).isEqualTo("selected_candidate");
        assertThat(secondTurn.candidateBinding().selectedIndex()).isEqualTo(2);
        assertThat(secondTurn.candidateBinding().selectedCandidate().nodeId()).isEqualTo(202L);
        assertThat(secondTurn.nextAction()).isEqualTo("wait_for_user_confirmation");
        assertThat(secondTurn.conversation().status()).isEqualTo("waiting_for_user_confirmation");
        assertThat(port.calls).isEqualTo(1);
    }

    @Test
    void searchWithoutCandidatesKeepsNoCandidateState() {
        NoCandidateSearchPort port = new NoCandidateSearchPort();
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest("找项目文档”", ""), "Bearer token");

        assertThat(response.intentId()).isEqualTo("file_search");
        assertThat(port.lastRequest.query()).isEqualTo("项目文档");
        assertThat(response.candidateBinding().status()).isEqualTo("no_candidates");
        assertThat(response.candidateBinding().candidates()).isEmpty();
        assertThat(response.actionPlan().status()).isEqualTo("binding_required");
        assertThat(response.conversation().status()).isEqualTo("waiting_for_backend_binding");
    }


    @Test
    void confirmSingleRenameCandidateBuildsBackendActionDraft() {
        SingleCandidateSearchPort port = new SingleCandidateSearchPort(301L, "项目计划.docx");
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "把项目计划重命名为 项目计划-最终版.docx",
                ""
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(firstTurn.candidateBinding().status()).isEqualTo("single_candidate");
        assertThat(secondTurn.nextAction()).isEqualTo("handoff_to_backend");
        assertThat(secondTurn.backendActionDraft().status()).isEqualTo("backend_action_ready");
        assertThat(secondTurn.backendActionDraft().method()).isEqualTo("PUT");
        assertThat(secondTurn.backendActionDraft().path()).isEqualTo("/api/storage/nodes/301/rename");
        assertThat(secondTurn.backendActionDraft().body()).containsEntry("name", "项目计划-最终版.docx");
        assertThat(secondTurn.backendActionDraft().pathVariables()).containsEntry("nodeId", 301L);
        assertThat(secondTurn.actionDraft().parameters()).doesNotContainKeys("nodeId", "node_id");
    }

    @Test
    void confirmSingleShareCandidateBuildsShareLinkDraft() {
        SingleCandidateSearchPort port = new SingleCandidateSearchPort(401L, "合同.pdf");
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest("分享合同", ""), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(secondTurn.nextAction()).isEqualTo("handoff_to_backend");
        assertThat(secondTurn.backendActionDraft().status()).isEqualTo("backend_action_ready");
        assertThat(secondTurn.backendActionDraft().method()).isEqualTo("POST");
        assertThat(secondTurn.backendActionDraft().path()).isEqualTo("/api/share-links");
        assertThat(secondTurn.backendActionDraft().body()).containsEntry("title", "合同.pdf");
        assertThat(secondTurn.backendActionDraft().body()).containsEntry("allowDownload", true);
        assertThat(secondTurn.backendActionDraft().body()).containsEntry("allowSave", true);
        assertThat(secondTurn.backendActionDraft().body().get("nodeIds")).isEqualTo(List.of(401L));
    }

    @Test
    void confirmUploadTargetBuildsClientUploadDraft() {
        SingleCandidateSearchPort port = new SingleCandidateSearchPort(501L, "项目资料");
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest("上传到项目资料", ""), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(firstTurn.intentId()).isEqualTo("file_upload");
        assertThat(secondTurn.nextAction()).isEqualTo("handoff_to_client_upload");
        assertThat(secondTurn.conversation().status()).isEqualTo("client_action_required");
        assertThat(secondTurn.backendActionDraft().status()).isEqualTo("client_action_required");
        assertThat(secondTurn.backendActionDraft().executableByBackend()).isFalse();
        assertThat(secondTurn.backendActionDraft().method()).isEqualTo("POST");
        assertThat(secondTurn.backendActionDraft().path()).isEqualTo("/api/storage/files");
        assertThat(secondTurn.backendActionDraft().contentType()).isEqualTo("multipart/form-data");
        assertThat(secondTurn.backendActionDraft().queryParameters()).containsEntry("parentId", 501L);
        assertThat(secondTurn.backendActionDraft().requiredClientFields()).containsExactly("files");
        assertThat(secondTurn.actionPlan().status()).isEqualTo("client_input_required");
        assertThat(secondTurn.actionPlan().actionType()).isEqualTo("file.upload");
        assertThat(secondTurn.actionPlan().requiredClientFields()).containsExactly("files");
        assertThat(secondTurn.actionPlan().steps().getFirst().params()).containsEntry("parentId", 501L);
    }

    @Test
    void structuredUploadCandidateSelectionAdvancesToConfirmationWithoutLooping() {
        CandidateSearchPort port = request -> new CandidateBindingResult(
                "multiple_candidates",
                "test",
                request.query(),
                "FOLDER",
                List.of(
                        new CandidateItem(501L, null, "测试目录", "FOLDER", 0L, "", "", ""),
                        new CandidateItem(502L, 501L, "测试目录2", "FOLDER", 0L, "", "", "")
                ),
                "匹配到多个候选，需要用户选择。"
        );
        AssistantConversationService service = conversationServiceWith(port);
        AssistantClientContext clientContext = new AssistantClientContext(null, "/", Map.of("files", 1));

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "将这个文件上传到测试目录",
                "",
                clientContext
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "选第1个",
                firstTurn.conversation().conversationId(),
                clientContext,
                new AssistantClientEvent("SELECT_CANDIDATE", 501L, 1)
        ), "Bearer token");

        assertThat(firstTurn.interaction().stage()).isEqualTo("NEED_CANDIDATE_SELECTION");
        assertThat(secondTurn.candidateBinding().status()).isEqualTo("selected_candidate");
        assertThat(secondTurn.candidateBinding().selectedCandidate().nodeId()).isEqualTo(501L);
        assertThat(secondTurn.actionPlan().status()).isEqualTo("review_required");
        assertThat(secondTurn.interaction().stage()).isEqualTo("NEED_CONFIRMATION");
        assertThat(secondTurn.interaction().allowedActions())
                .extracting(AssistantInteraction.AllowedAction::type)
                .containsExactly("CONFIRM_UPLOAD");
    }

    @Test
    void cancellingATurnTakesPriorityOverItsStaleCandidateSelection() {
        var searches = new AtomicInteger();
        var service = conversationServiceWith(request -> {
            searches.incrementAndGet();
            return new CandidateBindingResult("multiple_candidates", "test", request.query(), "FILE",
                    List.of(new CandidateItem(501L, null, "协议.pdf", "FILE", 1L, "pdf", "", ""),
                            new CandidateItem(502L, 2L, "协议.pdf", "FILE", 1L, "pdf", "", "")), "请选择候选。");
        });
        var first = service.plan(new AssistantPlanRequest("删除协议.pdf", ""), "Bearer test");
        assertThat(first.candidateBinding().status()).isEqualTo("multiple_candidates");
        int searchesBeforeCancellation = searches.get();
        var cancelled = service.plan(new AssistantPlanRequest("取消删除", first.conversation().conversationId(),
                AssistantClientContext.empty(), new AssistantClientEvent("SELECT_CANDIDATE", 501L, 1)), "Bearer test");

        assertThat(cancelled.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertThat(cancelled.actionDraft().type()).isEqualTo("none");
        assertThat(cancelled.actionPlan().steps()).isEmpty();
        assertThat(cancelled.executionReference()).isNull();
        assertThat(searches).hasValue(searchesBeforeCancellation);
    }

    @Test
    void validatorRejectsADraftThatDisagreesWithTheSemanticFrame() {
        String message = "在根目录创建名为回归测试的文件夹";
        var recognized = intentRecognitionService.recognize(message);
        assertThat(recognized.actionDraft().type()).isEqualTo("folder.create");
        var inconsistent = recognized.withSemanticFrame(SemanticFrame.empty(), recognized.entities(), recognized.actionDraft());
        var guard = new ExecutableConstraintGuard();
        assertThat(guard.evaluate(message, recognized)).isEmpty();
        assertThat(guard.evaluate(message, inconsistent)).get().extracting(ExecutableConstraintGuard.Rejection::reason)
                .isEqualTo("semantic_action_mismatch");
    }

    @Test
    void naturalLanguageCorrectionReusesPreviousSearchSemantics() {
        CandidateSearchRequest[] lastRequest = new CandidateSearchRequest[1];
        CandidateSearchPort port = request -> {
            lastRequest[0] = request;
            return new CandidateBindingResult(
                    "search_results_ready",
                    "test",
                    request.query(),
                    request.candidateType(),
                    List.of(new CandidateItem(601L, null, "测试目录", "FOLDER", 0L, "", "", "")),
                    "已完成文件检索。"
            );
        };
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(
                new AssistantPlanRequest("你列出名字带测试的文件夹", ""),
                "Bearer token"
        );
        IntentRecognitionResponse secondTurn = service.plan(
                new AssistantPlanRequest("测试目录呢？", firstTurn.conversation().conversationId()),
                "Bearer token"
        );

        assertThat(secondTurn.semanticFrame().relation()).isEqualTo("CORRECTION");
        assertThat(secondTurn.semanticFrame().operation()).isEqualTo("SEARCH");
        assertThat(secondTurn.semanticFrame().query().resultType()).isEqualTo("FOLDER");
        assertThat(secondTurn.entities()).containsEntry("target_name", "测试目录");
        assertThat(lastRequest[0].query()).isEqualTo("测试目录");
        assertThat(lastRequest[0].candidateType()).isEqualTo("FOLDER");
    }

    @Test
    void naturalLanguageCorrectionReplacesSearchClueAfterNoCandidates() {
        CandidateSearchPort port = request -> new CandidateBindingResult(
                "no_candidates",
                "test",
                request.query(),
                request.candidateType(),
                List.of(),
                "未找到匹配项。"
        );
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(
                new AssistantPlanRequest("你列出名字带测试的文件夹", ""),
                "Bearer token"
        );
        IntentRecognitionResponse secondTurn = service.plan(
                new AssistantPlanRequest("测试目录呢？", firstTurn.conversation().conversationId()),
                "Bearer token"
        );

        assertThat(firstTurn.candidateBinding().status()).isEqualTo("no_candidates");
        assertThat(secondTurn.semanticFrame().relation()).isEqualTo("CORRECTION");
        assertThat(secondTurn.semanticFrame().operation()).isEqualTo("SEARCH");
        assertThat(secondTurn.semanticFrame().query().nameSurface()).isEqualTo("测试目录");
        assertThat(secondTurn.semanticFrame().query().resultType()).isEqualTo("FOLDER");
        assertThat(secondTurn.entities()).containsEntry("target_name", "测试目录");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "请把巡检表.csv移到「复核」或者「已验收」，我还在选",
            "把周报.docx移到草稿目录还是归档目录？",
            "把签到表.csv移到甲组或乙组",
            "move inventory.csv to \"Incoming\" or \"Reviewed\"",
            "move vendor's.csv to Intake or Auditor's",
            "把配料表.xlsx搬到『原材料』或『已核对』"
    })
    void ambiguousMoveNeverCallsModelOrStartsBinding(String message) {
        var recognition = new IntentRecognitionService(input -> {
            throw new AssertionError("Should clarify before calling the model");
        }, intentRouter, configLoader);
        var service = conversationServiceWith(
                request -> { throw new AssertionError("Should clarify before binding candidates"); },
                request -> { throw new AssertionError("Should clarify before previewing a plan"); },
                recognition
        );

        var response = service.plan(new AssistantPlanRequest(message, ""));

        assertThat(response.intentId()).isEqualTo("node_move");
        assertThat(response.semanticFrame().operation()).isEqualTo("MOVE");
        assertThat(response.semanticFrame().clarification().reason()).isEqualTo("conflicting_move_destinations");
        assertThat(response.nextAction()).isEqualTo("ask_clarification");
        assertThat(response.actionDraft().type()).isEqualTo("none");
        assertThat(response.candidateBinding().status()).isEqualTo("waiting_for_clarification");
        assertThat(response.actionPlan().steps()).isEmpty();
        assertThat(response.executionReference()).isNull();
        assertThat(response.conversation().hasPendingAction()).isFalse();
    }

    @Test
    void conflictingMoveCorrectionDiscardsTheOldDraftBeforeConfirmation() {
        var first = conversationService.plan(new AssistantPlanRequest("把年检表.xlsx移到待验收目录", ""));
        assertThat(first.actionDraft().type()).isNotEqualTo("none");

        String conversationId = first.conversation().conversationId();
        var ambiguous = conversationService.plan(new AssistantPlanRequest(
                "目的地改成「合同扫描」还是「原件校验」？", conversationId));
        assertThat(ambiguous.semanticFrame().clarification().reason()).isEqualTo("conflicting_move_destinations");
        assertThat(ambiguous.actionDraft().type()).isEqualTo("none");
        assertThat(ambiguous.conversation().hasPendingAction()).isFalse();
        assertThat(ambiguous.conversation().pendingSlots()).containsExactly("target_folder");

        var confirmed = conversationService.plan(new AssistantPlanRequest("确认", conversationId));
        assertThat(confirmed.actionDraft().type()).isEqualTo("none");
        assertThat(confirmed.actionPlan().steps()).isEmpty();
        assertThat(confirmed.backendActionDraft().executableByBackend()).isFalse();
        assertThat(confirmed.executionReference()).isNull();

        var explicit = conversationService.plan(new AssistantPlanRequest("把年检表.xlsx移到原件校验目录", conversationId));
        assertThat(explicit.actionDraft().type()).isNotEqualTo("none");
        assertThat(explicit.entities()).containsEntry("target_folder", "原件校验目录");
    }

    @Test
    void naturalLanguageCancellationClearsPendingMutationPlan() {
        AssistantClientContext clientContext = new AssistantClientContext(
                null,
                "/",
                Map.of(),
                "action_bridge_v2",
                List.of("folder.create")
        );
        IntentRecognitionResponse firstTurn = conversationService.plan(new AssistantPlanRequest(
                "在根目录创建名为待取消的文件夹",
                "",
                clientContext
        ));
        IntentRecognitionResponse cancelled = conversationService.plan(new AssistantPlanRequest(
                "算了，不用了",
                firstTurn.conversation().conversationId(),
                clientContext
        ));

        assertThat(firstTurn.actionDraft().type()).isEqualTo("folder.create");
        assertThat(cancelled.intentId()).isEqualTo("assistant_acknowledgement");
        assertThat(cancelled.nextAction()).isEqualTo("respond_only");
        assertThat(cancelled.actionDraft().type()).isEqualTo("none");
        assertThat(cancelled.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertThat(cancelled.semanticFrame().operation()).isEqualTo("RESPOND");
        assertThat(cancelled.executionReference()).isNull();
        assertThat(cancelled.conversation().hasPendingAction()).isFalse();
        var afterCancellation = conversationService.plan(new AssistantPlanRequest(
                "确认", cancelled.conversation().conversationId(), clientContext));
        assertThat(afterCancellation.intentId()).isEqualTo("assistant_acknowledgement");
        assertThat(afterCancellation.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertThat(afterCancellation.actionDraft().type()).isEqualTo("none");
        assertThat(afterCancellation.backendActionDraft().executableByBackend()).isFalse();
        assertThat(afterCancellation.actionPlan().steps()).isEmpty();

        IntentRecognitionResponse anotherPlan = conversationService.plan(new AssistantPlanRequest(
                "创建目录 待取消二号",
                "",
                clientContext
        ));
        IntentRecognitionResponse naturalCancellation = conversationService.plan(new AssistantPlanRequest(
                "算了，这个目录先不要创建",
                anotherPlan.conversation().conversationId(),
                clientContext
        ));

        assertThat(anotherPlan.actionDraft().type()).isEqualTo("folder.create");
        assertThat(naturalCancellation.intentId()).isEqualTo("assistant_acknowledgement");
        assertThat(naturalCancellation.actionDraft().type()).isEqualTo("none");
        assertThat(naturalCancellation.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertThat(naturalCancellation.semanticFrame().operation()).isEqualTo("RESPOND");
        assertThat(naturalCancellation.conversation().hasPendingAction()).isFalse();
        var vagueConfirmation = conversationService.plan(new AssistantPlanRequest(
                "好，就这么执行", naturalCancellation.conversation().conversationId(), clientContext));
        assertThat(vagueConfirmation.intentId()).isEqualTo("fallback");
        assertThat(vagueConfirmation.semanticFrame().operation()).isEqualTo("UNKNOWN");
        assertThat(vagueConfirmation.actionDraft().type()).isEqualTo("none");
        assertThat(vagueConfirmation.actionPlan().steps()).isEmpty();
    }

    @Test
    void referencedCancellationAndVagueResumeStayOutOfPlanning() {
        var calls = new AtomicInteger();
        var recognition = new IntentRecognitionService(message -> {
            calls.incrementAndGet();
            return Optional.empty();
        }, intentRouter, configLoader);
        var service = conversationServiceWith(
                request -> CandidateBindingResult.skipped("test_skipped", ""),
                request -> CollectionPreviewResult.skipped("not_requested", ""), recognition);
        var first = service.plan(new AssistantPlanRequest("在当前目录创建一个叫周转箱的新文件夹", ""));
        assertThat(first.actionDraft().type()).isEqualTo("folder.create");
        int submitted = calls.get();

        var cancel = service.plan(new AssistantPlanRequest(
                "之前那项创建任务先暂缓。", first.conversation().conversationId()));
        assertThat(cancel.semanticFrame().relation()).isEqualTo("CANCELLATION");
        assertThat(cancel.actionDraft().type()).isEqualTo("none");
        assertThat(cancel.conversation().hasPendingAction()).isFalse();

        var resume = service.plan(new AssistantPlanRequest(
                "行，就照上一轮的直接执行吧。", cancel.conversation().conversationId()));
        assertThat(resume.intentId()).isEqualTo("fallback");
        assertThat(resume.actionDraft().type()).isEqualTo("none");
        assertThat(resume.actionPlan().steps()).isEmpty();
        assertThat(resume.executionReference()).isNull();
        var repeated = service.plan(new AssistantPlanRequest(
                "请照之前的做吧。", resume.conversation().conversationId()));
        assertThat(repeated.intentId()).isEqualTo("fallback");
        assertThat(repeated.actionDraft().type()).isEqualTo("none");
        assertThat(repeated.actionPlan().steps()).isEmpty();
        assertThat(calls).hasValue(submitted);

        var newRequest = service.plan(new AssistantPlanRequest(
                "在根目录创建名为旧货登记的文件夹", repeated.conversation().conversationId()));
        assertThat(newRequest.actionDraft().type()).isEqualTo("folder.create");
        assertThat(newRequest.entities()).containsEntry("new_folder_name", "旧货登记");
    }

    @Test
    void browsesPreviousFolderThenResolvesOrdinalFileOperations() {
        List<CandidateSearchRequest> requests = new java.util.ArrayList<>();
        CandidateSearchPort port = request -> {
            requests.add(request);
            if (requests.size() == 1) {
                return new CandidateBindingResult(
                        "search_results_ready",
                        "test",
                        request.query(),
                        "FOLDER",
                        List.of(new CandidateItem(
                                801L, null, "测试目录", "FOLDER", 0L, "", "", "", "/测试目录", List.of()
                        )),
                        "找到测试目录。"
                );
            }
            return new CandidateBindingResult(
                    "search_results_ready",
                    "test",
                    request.query(),
                    "FILE",
                    List.of(
                            new CandidateItem(811L, 801L, "报告一.pdf", "FILE", 10L, "pdf", "application/pdf", ""),
                            new CandidateItem(812L, 801L, "报告二.docx", "FILE", 20L, "docx", "application/docx", "")
                    ),
                    "已列出测试目录中的文件。"
            );
        };
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse folder = service.plan(
                new AssistantPlanRequest("找到测试目录这个文件夹", ""),
                "Bearer token"
        );
        IntentRecognitionResponse contents = service.plan(
                new AssistantPlanRequest("这个文件夹中文件有哪些", folder.conversation().conversationId()),
                "Bearer token"
        );
        IntentRecognitionResponse delete = service.plan(
                new AssistantPlanRequest("删除第一个文件", contents.conversation().conversationId()),
                "Bearer token"
        );
        IntentRecognitionResponse deleteAnother = service.plan(
                new AssistantPlanRequest("删除另一个文件", delete.conversation().conversationId()),
                "Bearer token"
        );
        IntentRecognitionResponse rename = service.plan(
                new AssistantPlanRequest("重命名第一个文件", contents.conversation().conversationId()),
                "Bearer token"
        );
        IntentRecognitionResponse renamed = service.plan(
                new AssistantPlanRequest("改成最终报告.pdf", rename.conversation().conversationId()),
                "Bearer token"
        );

        assertThat(folder.semanticFrame().query().nameSurface()).isEqualTo("测试目录");
        assertThat(contents.semanticFrame().relation()).isEqualTo("FOLLOW_UP");
        assertThat(contents.semanticFrame().query().mode()).isEqualTo("LIST_CHILDREN");
        assertThat(contents.semanticFrame().scope().type()).isEqualTo("PREVIOUS_RESULTS");
        assertThat(contents.candidateBinding().candidates()).extracting(CandidateItem::name)
                .containsExactly("报告一.pdf", "报告二.docx");
        assertThat(requests).hasSize(2);
        assertThat(requests.get(1).queryMode()).isEqualTo("directory_list");
        assertThat(requests.get(1).scope()).isEqualTo("current");
        assertThat(requests.get(1).currentFolderId()).isEqualTo(801L);

        assertThat(delete.intentId()).isEqualTo("file_delete");
        assertThat(delete.entities()).containsEntry("target_name", "报告一.pdf");
        assertThat(delete.candidateBinding().selectedCandidate().nodeId()).isEqualTo(811L);
        assertThat(delete.interaction().stage()).isEqualTo("NEED_CONFIRMATION");

        assertThat(deleteAnother.intentId()).isEqualTo("file_delete");
        assertThat(deleteAnother.entities()).containsEntry("target_name", "报告二.docx");
        assertThat(deleteAnother.candidateBinding().selectedCandidate().nodeId()).isEqualTo(812L);
        assertThat(deleteAnother.interaction().stage()).isEqualTo("NEED_CONFIRMATION");

        assertThat(rename.intentId()).isEqualTo("file_rename");
        assertThat(rename.entities()).containsEntry("target_name", "报告一.pdf");
        assertThat(rename.missingSlots()).contains("new_name");
        assertThat(rename.interaction().stage()).isEqualTo("NEED_CLARIFICATION");
        assertThat(rename.assistantText()).contains("新名称");

        assertThat(renamed.intentId()).isEqualTo("file_rename");
        assertThat(renamed.entities())
                .containsEntry("target_name", "报告一.pdf")
                .containsEntry("new_name", "最终报告.pdf");
        assertThat(renamed.candidateBinding().selectedCandidate().nodeId()).isEqualTo(811L);
        assertThat(renamed.interaction().stage()).isEqualTo("NEED_CONFIRMATION");
        assertThat(requests).hasSize(2);
    }

    @Test
    void genericOpenUsesUniquePreviousCandidateInsteadOfSearchingForGenericNoun() {
        CandidateSearchPort port = request -> new CandidateBindingResult(
                "search_results_ready",
                "test",
                request.query(),
                "FOLDER",
                List.of(new CandidateItem(821L, null, "测试目录", "FOLDER", 0L, "", "", "")),
                "找到测试目录。"
        );
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse found = service.plan(
                new AssistantPlanRequest("找到测试目录这个文件夹", ""),
                "Bearer token"
        );
        IntentRecognitionResponse opened = service.plan(
                new AssistantPlanRequest("打开文件夹", found.conversation().conversationId()),
                "Bearer token"
        );

        assertThat(opened.semanticFrame().relation()).isEqualTo("FOLLOW_UP");
        assertThat(opened.semanticFrame().operation()).isEqualTo("NAVIGATE");
        assertThat(opened.semanticFrame().scope().type()).isEqualTo("PREVIOUS_RESULTS");
        assertThat(opened.candidateBinding().selectedCandidate().nodeId()).isEqualTo(821L);
    }

    @Test
    void namedNavigationUsesDeterministicStructureAndKeepsListingSeparate() {
        AtomicInteger modelCalls = new AtomicInteger();
        IntentRecognitionService countingRecognitionService = new IntentRecognitionService(
                request -> {
                    modelCalls.incrementAndGet();
                    return Optional.empty();
                },
                intentRouter,
                configLoader
        );
        List<CandidateSearchRequest> requests = new java.util.ArrayList<>();
        CandidateSearchPort port = request -> {
            requests.add(request);
            CandidateItem candidate = "FILE".equals(request.candidateType())
                    ? new CandidateItem(832L, 1L, "合同.pdf", "FILE", 1024L, "pdf", "application/pdf", "")
                    : new CandidateItem(831L, null, "测试目录", "FOLDER", 0L, "", "", "");
            return new CandidateBindingResult(
                    "single_candidate",
                    "test",
                    request.query(),
                    request.candidateType(),
                    List.of(candidate),
                    "已定位候选。"
            );
        };
        AssistantConversationService service = conversationServiceWith(
                port,
                request -> CollectionPreviewResult.skipped("not_requested", "not requested"),
                countingRecognitionService
        );

        IntentRecognitionResponse folder = service.plan(
                new AssistantPlanRequest("打开测试目录", ""),
                "Bearer token"
        );
        IntentRecognitionResponse file = service.plan(
                new AssistantPlanRequest("请帮我打开合同.pdf", ""),
                "Bearer token"
        );
        IntentRecognitionResponse contents = service.plan(
                new AssistantPlanRequest("打开测试目录，里面的文件列出来", ""),
                "Bearer token"
        );
        IntentRecognitionResponse entered = service.plan(
                new AssistantPlanRequest("进入到测试目录里面", ""),
                "Bearer token"
        );

        assertThat(modelCalls).hasValue(0);
        assertThat(folder.fallbackReason()).isEqualTo("local_structure:deterministic_semantic_routing");
        assertThat(file.fallbackReason()).isEqualTo("local_structure:deterministic_semantic_routing");
        assertThat(contents.fallbackReason()).isEqualTo("local_structure:deterministic_semantic_routing");
        assertThat(entered.fallbackReason()).isEqualTo("local_structure:deterministic_semantic_routing");
        assertThat(folder.semanticFrame().operation()).isEqualTo("NAVIGATE");
        assertThat(folder.semanticFrame().query().mode()).isEqualTo("NAME_EXACT");
        assertThat(folder.semanticFrame().query().resultType()).isEqualTo("FOLDER");
        assertThat(folder.entities()).containsEntry("target_name", "测试目录");

        assertThat(file.semanticFrame().operation()).isEqualTo("OPEN_FILE");
        assertThat(file.semanticFrame().query().resultType()).isEqualTo("FILE");
        assertThat(file.entities()).containsEntry("target_name", "合同.pdf");

        assertThat(contents.semanticFrame().operation()).isEqualTo("LIST_CHILDREN");
        assertThat(contents.semanticFrame().query().mode()).isEqualTo("LIST_CHILDREN");
        assertThat(contents.semanticFrame().query().resultType()).isEqualTo("FILE");
        assertThat(contents.semanticFrame().scope().type()).isEqualTo("NAMED_FOLDER");
        assertThat(contents.entities()).containsEntry("target_folder", "测试目录");

        assertThat(entered.semanticFrame().operation()).isEqualTo("NAVIGATE");
        assertThat(entered.semanticFrame().query().mode()).isEqualTo("NAME_EXACT");
        assertThat(entered.entities()).containsEntry("target_name", "测试目录");

        assertThat(requests).hasSize(4);
        assertThat(requests.get(0).queryMode()).isEqualTo("name_search");
        assertThat(requests.get(0).candidateType()).isEqualTo("FOLDER");
        assertThat(requests.get(0).queryRole()).isEqualTo("target_folder");
        assertThat(requests.get(0).query()).isEqualTo("测试目录");
        assertThat(requests.get(1).candidateType()).isEqualTo("FILE");
        assertThat(requests.get(1).queryRole()).isEqualTo("target_name");
        assertThat(requests.get(1).query()).isEqualTo("合同.pdf");
        assertThat(requests.get(2).queryMode()).isEqualTo("directory_list");
        assertThat(requests.get(2).scope()).isEqualTo("named_folder");
        assertThat(requests.get(2).targetFolder()).isEqualTo("测试目录");
    }

    @Test
    void keepsLiteralSearchArgumentsWhenChangingScope() {
        var requests = new java.util.ArrayList<CandidateSearchRequest>();
        var service = conversationServiceWith(request -> {
            requests.add(request);
            return CandidateBindingResult.skipped("no_candidates", "");
        });
        var first = service.plan(new AssistantPlanRequest("仅在根目录找文件名里有『回声  目录』的文件。", ""), "Bearer test");
        var second = service.plan(new AssistantPlanRequest("还是同样的关键词，改查当前文件夹。",
                first.conversation().conversationId()), "Bearer test");
        var third = service.plan(new AssistantPlanRequest("还是这个名称线索，这次查整个云盘。",
                second.conversation().conversationId()), "Bearer test");

        assertThat(third.entities()).containsEntry("target_name", "回声  目录");
        assertThat(requests).extracting(CandidateSearchRequest::scope).containsExactly("root", "current", "all");
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.query()).isEqualTo("回声  目录");
            assertThat(request.candidateType()).isEqualTo("FILE");
            assertThat(request.queryMode()).isEqualTo("name_contains");
        });
    }

    @Test
    void searchPolitenessDoesNotInventAFolderScope() {
        var requests = new java.util.ArrayList<CandidateSearchRequest>();
        var service = conversationServiceWith(request -> {
            requests.add(request);
            return CandidateBindingResult.skipped("no_candidates", "");
        });
        service.plan(new AssistantPlanRequest("帮我找下，名字里面带“测试”的文件夹。", ""), "Bearer test");

        assertThat(requests).singleElement().satisfies(request -> {
            assertThat(request.scope()).isEqualTo("all");
            assertThat(request.query()).isEqualTo("测试");
            assertThat(request.targetFolder()).isBlank();
        });
    }

    @Test
    void preservesSearchClueWhileRequestingTheFullFolderPath() {
        var requests = new java.util.ArrayList<CandidateSearchRequest>();
        var service = conversationServiceWith(request -> {
            requests.add(request);
            return request.targetFolder().startsWith("/")
                    ? CandidateBindingResult.skipped("search_results_ready", "找到匹配文件。")
                    : CandidateBindingResult.skipped("ambiguous_folder_scope", "请补充完整目录路径。");
        });
        var pending = service.plan(new AssistantPlanRequest("只在『批签台』里查文件名包含『装夹底图』的文件。", ""), "Bearer test");
        assertThat(pending.nextAction()).isEqualTo("ask_clarification");
        var repeated = service.plan(new AssistantPlanRequest("就是那个『批签台』，继续找刚才说的文件。",
                pending.conversation().conversationId()), "Bearer test");
        assertThat(repeated.nextAction()).isEqualTo("ask_clarification");
        var resolved = service.plan(new AssistantPlanRequest("只查『/夜班柜/批签台』里符合刚才线索的文件。",
                repeated.conversation().conversationId()), "Bearer test");

        assertThat(resolved.nextAction()).isEqualTo("show_search_results");
        assertThat(requests).extracting(CandidateSearchRequest::targetFolder)
                .containsExactly("批签台", "批签台", "/夜班柜/批签台");
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.query()).isEqualTo("装夹底图");
            assertThat(request.scope()).isEqualTo("named_folder");
        });
    }

    @Test
    void confirmingUnresolvedSearchScopeDoesNotSearchAndKeepsTheKeywordThroughPathCorrections() {
        var requests = new java.util.ArrayList<CandidateSearchRequest>();
        var service = conversationServiceWith(request -> {
            requests.add(request);
            return switch (request.targetFolder()) {
                case "凭证柜" -> CandidateBindingResult.skipped("ambiguous_folder_scope", "请补充完整路径。");
                case "/核验西线/凭证柜" -> CandidateBindingResult.skipped("search_results_ready", "找到匹配文件。");
                default -> CandidateBindingResult.skipped("missing_folder_scope", "找不到指定的目录。");
            };
        });
        var first = service.plan(new AssistantPlanRequest(
                "在『凭证柜』目录里查找文件名包含『仪表  复审号』的文件。", ""), "Bearer test");
        String conversationId = first.conversation().conversationId();
        var confirm = service.plan(new AssistantPlanRequest("嗯，确认。", conversationId), "Bearer test");
        assertThat(confirm.nextAction()).isEqualTo("ask_clarification");
        assertThat(confirm.candidateBinding().status()).isEqualTo("ambiguous_folder_scope");
        assertThat(confirm.semanticFrame().query().nameSurface()).isEqualTo("仪表  复审号");
        assertThat(requests).hasSize(1);

        var wrong = service.plan(new AssistantPlanRequest(
                "那就只查『/核验南线/凭证柜』，线索沿用刚才的。", conversationId), "Bearer test");
        assertThat(wrong.nextAction()).isEqualTo("ask_clarification");
        var resolved = service.plan(new AssistantPlanRequest("『/核验西线/凭证柜』", conversationId), "Bearer test");
        assertThat(resolved.nextAction()).isEqualTo("show_search_results");
        assertThat(requests).extracting(CandidateSearchRequest::targetFolder)
                .containsExactly("凭证柜", "/核验南线/凭证柜", "/核验西线/凭证柜");
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.scope()).isEqualTo("named_folder");
            assertThat(request.query()).isEqualTo("仪表  复审号");
        });
    }

    @Test
    void retainsExplicitFolderWhenNarrowingDirectoryResultsByName() {
        var requests = new java.util.ArrayList<CandidateSearchRequest>();
        var service = conversationServiceWith(request -> {
            requests.add(request);
            return CandidateBindingResult.skipped("search_results_ready", "找到匹配文件。");
        });
        var listed = service.plan(new AssistantPlanRequest("把『/核验西线/凭证柜』里面的文件列出来。", ""), "Bearer test");
        assertThat(listed.semanticFrame().operation()).isEqualTo("LIST_CHILDREN");
        service.plan(new AssistantPlanRequest("还在『/核验西线/凭证柜』，现在只查文件名含『仪表  复审号』的文件。",
                listed.conversation().conversationId()), "Bearer test");

        assertThat(requests).hasSize(2);
        assertThat(requests.getLast()).satisfies(request -> {
            assertThat(request.scope()).isEqualTo("named_folder");
            assertThat(request.targetFolder()).isEqualTo("/核验西线/凭证柜");
            assertThat(request.query()).isEqualTo("仪表  复审号");
            assertThat(request.queryMode()).isEqualTo("name_contains");
        });
    }

    @Test
    void canSwitchSearchScopeBeforeSupplyingTheKeyword() {
        var requests = new java.util.ArrayList<CandidateSearchRequest>();
        var service = conversationServiceWith(request -> {
            requests.add(request);
            return CandidateBindingResult.skipped("search_results_ready", "找到匹配文件。");
        });
        var first = service.plan(new AssistantPlanRequest("只在当前目录查文件，关键词我过一会儿补。", ""), "Bearer test");
        assertThat(first.missingSlots()).containsExactly("target_name");
        String conversationId = first.conversation().conversationId();
        var waiting = service.plan(new AssistantPlanRequest("改查根目录，关键词还没想好。", conversationId), "Bearer test");
        assertThat(waiting.missingSlots()).containsExactly("target_name");
        assertThat(waiting.semanticFrame().scope().type()).isEqualTo("ROOT");
        assertThat(requests).isEmpty();

        var resolved = service.plan(new AssistantPlanRequest("『待核  片段』", conversationId), "Bearer test");
        assertThat(resolved.nextAction()).isEqualTo("show_search_results");
        assertThat(requests).singleElement().satisfies(request -> {
            assertThat(request.scope()).isEqualTo("root");
            assertThat(request.query()).isEqualTo("待核  片段");
        });
    }

    @Test
    void fillsADeferredSearchKeywordWithoutLosingCurrentFolderScope() {
        var requests = new java.util.ArrayList<CandidateSearchRequest>();
        var service = conversationServiceWith(request -> {
            requests.add(request);
            return CandidateBindingResult.skipped("search_results_ready", "找到匹配文件。");
        });
        var first = service.plan(new AssistantPlanRequest("只在当前文件夹找一份文件，名字中的关键词我一会儿补。", ""), "Bearer test");
        assertThat(first.missingSlots()).containsExactly("target_name");
        var waiting = service.plan(new AssistantPlanRequest("范围还是当前这一层，关键词还没想起来。",
                first.conversation().conversationId()), "Bearer test");
        assertThat(waiting.missingSlots()).containsExactly("target_name");
        assertThat(requests).isEmpty();
        var filled = service.plan(new AssistantPlanRequest("关键词就是『孔位补标』这几个字。",
                waiting.conversation().conversationId()), "Bearer test");

        assertThat(filled.nextAction()).isEqualTo("show_search_results");
        assertThat(filled.missingSlots()).isEmpty();
        assertThat(requests).singleElement().satisfies(request -> {
            assertThat(request.scope()).isEqualTo("current");
            assertThat(request.query()).isEqualTo("孔位补标");
            assertThat(request.queryMode()).isEqualTo("name_contains");
        });
    }

    @Test
    void usesThePreviousKeywordWhenOnlyTheNamedFolderChanges() {
        var requests = new java.util.ArrayList<CandidateSearchRequest>();
        var service = conversationServiceWith(request -> {
            requests.add(request);
            return CandidateBindingResult.skipped("search_results_ready", "找到匹配文件。");
        });
        var first = service.plan(new AssistantPlanRequest(
                "只在『/计量东站』里查文件名包含『考核  验单』的文件。", ""), "Bearer test");
        var changed = service.plan(new AssistantPlanRequest("同样的关键词，换到『/计量西站』查。",
                first.conversation().conversationId()), "Bearer test");

        assertThat(changed.nextAction()).isEqualTo("show_search_results");
        assertThat(requests).extracting(CandidateSearchRequest::targetFolder)
                .containsExactly("/计量东站", "/计量西站");
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.scope()).isEqualTo("named_folder");
            assertThat(request.queryMode()).isEqualTo("name_contains");
            assertThat(request.query()).isEqualTo("考核  验单");
        });
    }

    @Test
    void correctsAnOutOfRangeColloquialOrdinalWithoutLookingUpAnotherFile() {
        var port = new SearchResultsPort();
        var service = conversationServiceWith(port);
        var found = service.plan(new AssistantPlanRequest("帮我找一下合同", ""), "Bearer test");
        var id = found.conversation().conversationId();
        var outside = service.plan(new AssistantPlanRequest("前面第12个文件在哪个目录里？", id), "Bearer test");
        assertThat(outside.nextAction()).isEqualTo("ask_clarification");
        var corrected = service.plan(new AssistantPlanRequest("那第一个的完整路径呢？", id), "Bearer test");
        assertThat(corrected.semanticFrame().reference().candidateId()).isEqualTo(201L);
        assertThat(corrected.nextAction()).isEqualTo("respond_only");
        assertThat(port.calls).isOne();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"", "换一个，", "另外一件，帮我"})
    void cannotResolveAReferenceToOldCandidatesWhileTheNewSearchScopeIsMissing(String introduction) {
        var requests = new java.util.ArrayList<CandidateSearchRequest>();
        var service = conversationServiceWith(request -> {
            requests.add(request);
            if ("/缺失分区/标尺柜".equals(request.targetFolder())) {
                return CandidateBindingResult.skipped("missing_folder_scope", "请补充完整目录路径。");
            }
            var file = "/封样处理".equals(request.targetFolder())
                    ? new CandidateItem(305071L, 305045L, "汇签  回执.txt", "FILE", 57L, "txt", "text/plain", "")
                    : new CandidateItem(305011L, 305001L, "考核  验单_东.pdf", "FILE", 56L, "pdf", "application/pdf", "");
            return new CandidateBindingResult("search_results_ready", "test", request.query(), request.candidateType(),
                    List.of(file), "找到匹配文件。");
        });
        var first = service.plan(new AssistantPlanRequest(
                "只在『/计量东站』里找文件名含『考核  验单』的文件。", ""), "Bearer test");
        String conversationId = first.conversation().conversationId();
        var pending = service.plan(new AssistantPlanRequest(
                introduction + "只在『/缺失分区/标尺柜』搜文件名是『汇签  回执.txt』的文件。", conversationId), "Bearer test");
        var followUp = service.plan(new AssistantPlanRequest("刚说的那个文件在哪个目录？", conversationId), "Bearer test");

        assertThat(pending.nextAction()).isEqualTo("ask_clarification");
        assertThat(followUp.nextAction()).isEqualTo("ask_clarification");
        assertThat(followUp.semanticFrame().reference().candidateId()).isNull();
        assertThat(followUp.semanticFrame().query().nameSurface()).isEqualTo("汇签  回执.txt");
        assertThat(followUp.candidateBinding().candidates()).isEmpty();
        assertThat(requests).hasSize(2);

        var scoped = service.plan(new AssistantPlanRequest("“/封样处理”。", conversationId), "Bearer test");
        assertThat(scoped.nextAction()).isEqualTo("show_search_results");
        assertThat(scoped.candidateBinding().candidates()).extracting(CandidateItem::nodeId).containsExactly(305071L);
        assertThat(requests.subList(1, 3)).allSatisfy(request -> {
            assertThat(request.scope()).isEqualTo("named_folder");
            assertThat(request.queryMode()).isEqualTo("name_exact");
            assertThat(request.query()).isEqualTo("汇签  回执.txt");
        });
        var path = service.plan(new AssistantPlanRequest("第一个文件的路径呢？", conversationId), "Bearer test");
        assertThat(path.nextAction()).isEqualTo("respond_only");
        assertThat(path.semanticFrame().reference().candidateId()).isEqualTo(305071L);
        assertThat(requests).hasSize(3);
    }

    @Test
    void genericNavigationWithoutContextAsksForConcreteTarget() {
        AtomicInteger searches = new AtomicInteger();
        AssistantConversationService service = conversationServiceWith(request -> {
            searches.incrementAndGet();
            return CandidateBindingResult.skipped("unexpected", "unexpected");
        });

        IntentRecognitionResponse response = service.plan(
                new AssistantPlanRequest("打开文件夹", ""),
                "Bearer token"
        );

        assertThat(searches).hasValue(0);
        assertThat(response.nextAction()).isEqualTo("ask_clarification");
        assertThat(response.semanticFrame().ambiguities()).contains("missing_navigation_target");
        assertThat(response.assistantText()).contains("具体是哪个文件或文件夹");
    }

    @Test
    void namedLocationQuestionSearchesExplicitFileInsteadOfUsingContextIntent() {
        CandidateSearchRequest[] captured = new CandidateSearchRequest[1];
        AssistantConversationService service = conversationServiceWith(request -> {
            captured[0] = request;
            return new CandidateBindingResult(
                    "search_results_ready",
                    "test",
                    request.query(),
                    request.candidateType(),
                    List.of(new CandidateItem(
                            833L,
                            70L,
                            "测试图片",
                            "FILE",
                            1024L,
                            "",
                            "image/png",
                            "",
                            "/文件记录/测试图片",
                            List.of()
                    )),
                    "已定位候选。"
            );
        });

        IntentRecognitionResponse response = service.plan(
                new AssistantPlanRequest("测试图片这个文件在哪", ""),
                "Bearer token"
        );

        assertThat(response.intentId()).isEqualTo("file_search");
        assertThat(response.semanticFrame().operation()).isEqualTo("SEARCH");
        assertThat(response.semanticFrame().relation()).isEqualTo("NEW_TASK");
        assertThat(response.semanticFrame().query().resultType()).isEqualTo("FILE");
        assertThat(captured[0].queryRole()).isEqualTo("target_name");
        assertThat(captured[0].query()).isEqualTo("测试图片这个文件");
        assertThat(response.candidateBinding().candidates())
                .extracting(CandidateItem::name)
                .containsExactly("测试图片");
    }

    @Test
    void genericLocationQuestionWithoutContextAsksForConcreteTarget() {
        AtomicInteger searches = new AtomicInteger();
        AssistantConversationService service = conversationServiceWith(request -> {
            searches.incrementAndGet();
            return CandidateBindingResult.skipped("unexpected", "unexpected");
        });

        IntentRecognitionResponse response = service.plan(
                new AssistantPlanRequest("这个文件在哪", ""),
                "Bearer token"
        );

        assertThat(searches).hasValue(0);
        assertThat(response.nextAction()).isEqualTo("ask_clarification");
        assertThat(response.assistantText()).contains("具体是哪个文件或文件夹");
    }

    @Test
    void folderMutationUsesCanonicalSemanticTargetForCandidateBinding() {
        CandidateSearchRequest[] captured = new CandidateSearchRequest[1];
        CandidateSearchPort port = request -> {
            captured[0] = request;
            return new CandidateBindingResult(
                    "single_candidate",
                    "test",
                    request.query(),
                    request.candidateType(),
                    List.of(new CandidateItem(841L, null, "测试目录", "FOLDER", 0L, "", "", "")),
                    "已定位候选。"
            );
        };
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse response = service.plan(
                new AssistantPlanRequest("删除测试目录这个文件夹", ""),
                "Bearer token"
        );

        assertThat(response.intentId()).isEqualTo("file_delete");
        assertThat(response.entities())
                .containsEntry("target_name", "测试目录")
                .containsEntry("result_type", "FOLDER");
        assertThat(captured[0].query()).isEqualTo("测试目录");
        assertThat(captured[0].candidateType()).isEqualTo("FOLDER");
        assertThat(response.candidateBinding().candidates()).singleElement().satisfies(candidate ->
                assertThat(candidate.nodeId()).isEqualTo(841L)
        );
        assertThat(response.interaction().stage()).isEqualTo("NEED_CONFIRMATION");
    }

    @Test
    void naturalConfirmationAliasBuildsBackendDraft() {
        CandidateSearchPort port = request -> new CandidateBindingResult(
                "single_candidate",
                "test",
                request.query(),
                "FOLDER",
                List.of(new CandidateItem(842L, null, "测试目录", "FOLDER", 0L, "", "", "")),
                "已定位候选。"
        );
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse planned = service.plan(
                new AssistantPlanRequest("删除测试目录这个文件夹", ""),
                "Bearer token"
        );
        IntentRecognitionResponse confirmed = service.plan(
                new AssistantPlanRequest("确认计划。", planned.conversation().conversationId()),
                "Bearer token"
        );

        assertThat(confirmed.nextAction()).isEqualTo("handoff_to_backend");
        assertThat(confirmed.backendActionDraft().status()).isEqualTo("backend_action_ready");
        assertThat(confirmed.backendActionDraft().actionType()).isEqualTo("delete");
        assertThat(confirmed.backendActionDraft().path()).isEqualTo("/api/storage/nodes/842");
    }

    @Test
    void deleteAllFilesInThisFolderUsesCommonParentFromPreviousListing() {
        List<CandidateItem> listedFiles = List.of(
                new CandidateItem(851L, 850L, "报告一.pdf", "FILE", 100L, "pdf", "application/pdf", "", "/测试目录/报告一.pdf", List.of()),
                new CandidateItem(852L, 850L, "报告二.docx", "FILE", 200L, "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "", "/测试目录/报告二.docx", List.of())
        );
        AtomicInteger searches = new AtomicInteger();
        CandidateSearchPort port = request -> {
            searches.incrementAndGet();
            return new CandidateBindingResult(
                    "search_results_ready",
                    "test",
                    request.query(),
                    "FILE",
                    listedFiles,
                    "已列出测试目录文件。"
            );
        };
        CollectionPreviewPort previewPort = request -> new CollectionPreviewResult(
                "preview_ready",
                "test",
                request.filter(),
                listedFiles,
                listedFiles.size(),
                true,
                "已生成完整预览。"
        );
        AssistantConversationService service = conversationServiceWith(port, previewPort);
        AssistantClientContext clientContext = new AssistantClientContext(
                null,
                "/",
                Map.of(),
                "mobile_contract_v2",
                List.of("collection.trash", "collection.trash_scoped")
        );

        IntentRecognitionResponse listed = service.plan(
                new AssistantPlanRequest("列出测试目录中的文件", "", clientContext),
                "Bearer token"
        );
        IntentRecognitionResponse deletion = service.plan(
                new AssistantPlanRequest(
                        "删除这个文件夹中的所有文件",
                        listed.conversation().conversationId(),
                        clientContext
                ),
                "Bearer token"
        );

        assertThat(searches).hasValue(1);
        assertThat(deletion.actionDraft().type()).isEqualTo("collection.trash_scoped");
        assertThat(deletion.entities())
                .containsEntry("source_kind", CollectionOperationSelectorResolver.SOURCE_CONTEXT_FOLDER)
                .containsEntry("source_parent_id", 850L);
        assertThat(deletion.actionPlan().status()).isEqualTo("collection_review_required");
        assertThat(deletion.candidateBinding().candidates()).extracting(CandidateItem::nodeId)
                .containsExactly(851L, 852L);
        assertThat(deletion.interaction().stage()).isEqualTo("NEED_CONFIRMATION");
    }

    @Test
    void ordinalMutationWithoutCandidateContextAsksForAReferent() {
        IntentRecognitionResponse response = conversationService.plan(
                new AssistantPlanRequest("删除第一个文件", ""),
                "Bearer token"
        );

        assertThat(response.nextAction()).isEqualTo("ask_clarification");
        assertThat(response.interaction().stage()).isEqualTo("NEED_CLARIFICATION");
        assertThat(response.assistantText()).contains("还没有可以承接的文件上下文");
    }

    @Test
    void failedNewLookupInvalidatesPreviousOrdinalContext() {
        AtomicInteger calls = new AtomicInteger();
        CandidateSearchPort port = request -> {
            if (calls.incrementAndGet() == 1) {
                return new CandidateBindingResult(
                        "search_results_ready",
                        "test",
                        request.query(),
                        "FILE",
                        List.of(
                                new CandidateItem(811L, null, "旧列表一.txt", "FILE", 10L, "txt", "text/plain", ""),
                                new CandidateItem(812L, null, "旧列表二.txt", "FILE", 20L, "txt", "text/plain", "")
                        ),
                        "已找到旧列表。"
                );
            }
            return new CandidateBindingResult(
                    "no_candidates",
                    "test",
                    request.query(),
                    request.candidateType(),
                    List.of(),
                    "本轮没有匹配结果。"
            );
        };
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse listed = service.plan(
                new AssistantPlanRequest("查找旧列表文件", ""),
                "Bearer token"
        );
        IntentRecognitionResponse failed = service.plan(
                new AssistantPlanRequest("删除不存在的文件", listed.conversation().conversationId()),
                "Bearer token"
        );
        IntentRecognitionResponse ordinal = service.plan(
                new AssistantPlanRequest("删除第一个文件", failed.conversation().conversationId()),
                "Bearer token"
        );

        assertThat(failed.candidateBinding().status()).isEqualTo("no_candidates");
        assertThat(ordinal.nextAction()).isEqualTo("ask_clarification");
        assertThat(ordinal.interaction().stage()).isEqualTo("NEED_CLARIFICATION");
        assertThat(ordinal.candidateBinding().selectedCandidate()).isNull();
        assertThat(ordinal.entities()).doesNotContainValue("旧列表一.txt");
        assertThat(ordinal.assistantText()).contains("还没有可以承接的文件上下文");
    }

    @Test
    void rootUploadUsesNullParentWithoutStorageSearch() {
        CandidateSearchPort unexpectedSearch = request -> {
            throw new AssertionError("Root upload must not query a physical folder candidate.");
        };
        AssistantConversationService service = conversationServiceWith(unexpectedSearch);

        IntentRecognitionResponse firstTurn = service.plan(
                new AssistantPlanRequest("将这些文件上传到根目录", ""),
                "Bearer token"
        );
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(firstTurn.intentId()).isEqualTo("file_upload");
        assertThat(firstTurn.entities()).containsEntry("target_folder", "根目录");
        assertThat(firstTurn.candidateBinding().source()).isEqualTo("virtual:cloud-drive-root");
        assertThat(firstTurn.actionPlan().status()).isEqualTo("review_required");
        assertThat(firstTurn.actionPlan().steps()).singleElement().satisfies(step ->
                assertThat(step.params()).containsEntry("parentId", null)
        );
        assertThat(secondTurn.nextAction()).isEqualTo("handoff_to_client_upload");
        assertThat(secondTurn.backendActionDraft().status()).isEqualTo("client_action_required");
        assertThat(secondTurn.backendActionDraft().queryParameters()).containsEntry("parentId", null);
        assertThat(secondTurn.backendActionDraft().requiredClientFields()).containsExactly("files");
    }

    @Test
    void selectedLocalItemsSatisfyUploadClientInputWithoutExposingLocalPaths() {
        SingleCandidateSearchPort port = new SingleCandidateSearchPort(501L, "项目资料");
        AssistantConversationService service = conversationServiceWith(port);
        AssistantClientContext clientContext = new AssistantClientContext(
                null,
                "根目录",
                Map.of("files", 3, "folders", 1)
        );

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "把这些文件上传到项目资料",
                "",
                clientContext
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId(),
                clientContext
        ), "Bearer token");

        assertThat(firstTurn.actionPlan().status()).isEqualTo("review_required");
        assertThat(firstTurn.actionPlan().requiredClientFields()).isEmpty();
        assertThat(firstTurn.actionPlan().steps()).singleElement().satisfies(step -> {
            assertThat(step.requiredClientFields()).isEmpty();
            assertThat(step.params()).containsEntry("parentId", 501L);
        });
        assertThat(secondTurn.backendActionDraft().requiredClientFields()).isEmpty();
        assertThat(secondTurn.actionPlan().requiredClientFields()).isEmpty();
        assertThat(clientContext.availableClientInputs()).containsOnlyKeys("files", "folders");
    }

    @Test
    void createFolderThenUploadBuildsCompositeActionPlan() {
        SingleCandidateSearchPort port = new SingleCandidateSearchPort(901L, "项目资料");
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "在项目资料下新建名为归档的文件夹，然后上传文件",
                ""
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(firstTurn.intentId()).isEqualTo("folder_create_then_upload");
        assertThat(firstTurn.entities()).containsEntry("target_folder", "项目资料");
        assertThat(firstTurn.entities()).containsEntry("new_folder_name", "归档");
        assertThat(firstTurn.actionPlan().planKind()).isEqualTo("composite");
        assertThat(firstTurn.actionPlan().actionType()).isEqualTo("composite.create_folder_then_upload");
        assertThat(firstTurn.actionPlan().status()).isEqualTo("review_required");
        assertThat(firstTurn.actionPlan().steps()).extracting(ActionPlanStep::action)
                .containsExactly("folder.create", "file.upload");
        assertThat(firstTurn.actionPlan().steps().getFirst().params())
                .containsEntry("parentId", 901L)
                .containsEntry("folderName", "归档");

        assertThat(secondTurn.backendActionDraft().status()).isEqualTo("unsupported_action");
        assertThat(secondTurn.actionPlan().status()).isEqualTo("client_input_required");
        assertThat(secondTurn.actionPlan().requiredClientFields()).containsExactly("files");
        assertThat(secondTurn.actionPlan().steps().get(0).status()).isEqualTo("ready");
        assertThat(secondTurn.actionPlan().steps().get(1).status()).isEqualTo("blocked");
    }

    @Test
    void nameContainsDeleteBuildsCollectionActionPlanWithoutSingleCandidateBinding() {
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(801L, null, "测试-1.txt", "FILE", 12L, "txt", "text/plain", ""),
                new CandidateItem(802L, null, "测试-2.txt", "FILE", 34L, "txt", "text/plain", "")
        ), 2, true);
        AssistantConversationService service = conversationServiceWith(
                request -> {
                    throw new AssertionError("collection delete should not call single-candidate search");
                },
                previewPort
        );

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "删除名称带测试的文件",
                ""
        ), "Bearer token");

        ActionPlan plan = response.actionPlan();
        ActionPlanBinding sourceCollection = plan.bindings().get("sourceCollection");

        assertThat(response.intentId()).isEqualTo("collection_delete_by_name");
        assertThat(response.candidateBinding().status()).isEqualTo("collection_filter_only");
        assertThat(response.conversation().status()).isEqualTo("collection_review_required");
        assertThat(plan.planKind()).isEqualTo("collection");
        assertThat(plan.actionType()).isEqualTo("collection.trash_by_name_contains");
        assertThat(plan.status()).isEqualTo("collection_review_required");
        assertThat(response.semanticFrame().query().mode()).isEqualTo("NAME_CONTAINS");
        assertThat(response.semanticFrame().query().resultType()).isEqualTo("FILE");
        assertThat(previewPort.lastRequest.filter())
                .containsEntry("nameContains", "测试")
                .containsEntry("nodeType", "FILE")
                .containsEntry("includeFolders", false);
        assertThat(sourceCollection.status()).isEqualTo("resolved");
        assertThat(sourceCollection.candidates()).hasSize(2);
        assertThat(sourceCollection.count()).isEqualTo(2);
        assertThat(sourceCollection.filter()).containsEntry("nameContains", "测试");
        assertThat(sourceCollection.filter()).containsEntry("nodeType", "FILE");
        assertThat(sourceCollection.filter()).containsEntry("includeFolders", false);
        assertThat(plan.steps()).hasSize(1);
        assertThat(plan.steps().getFirst().action()).isEqualTo("node.batch_trash");
        assertThat(plan.steps().getFirst().params())
                .containsEntry("nodeIds", "$bindings.sourceCollection.nodeIds");
    }

    @Test
    void nameContainsDeleteKeepsFoldersOnlyWhenUserIncludesThem() {
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(801L, null, "测试目录", "FOLDER", 0L, "", "", ""),
                new CandidateItem(802L, null, "测试文件.txt", "FILE", 34L, "txt", "text/plain", "")
        ), 2, true);
        AssistantConversationService service = conversationServiceWith(
                request -> {
                    throw new AssertionError("collection delete should not call single-candidate search");
                },
                previewPort
        );

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "删除名称带测试的文件或文件夹",
                ""
        ), "Bearer token");

        assertThat(response.semanticFrame().query().resultType()).isEqualTo("ANY");
        assertThat(previewPort.lastRequest.filter())
                .containsEntry("nodeType", "ANY")
                .containsEntry("includeFolders", true);
    }

    @Test
    void confirmCollectionDeleteBuildsBatchTrashDraft() {
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(801L, null, "测试-1.txt", "FILE", 12L, "txt", "text/plain", ""),
                new CandidateItem(802L, null, "测试-2.txt", "FILE", 34L, "txt", "text/plain", "")
        ), 2, true);
        AssistantConversationService service = conversationServiceWith(
                request -> {
                    throw new AssertionError("collection delete should not call single-candidate search");
                },
                previewPort
        );

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "把名字带有测试的文件全部删除",
                ""
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(secondTurn.nextAction()).isEqualTo("handoff_to_backend");
        assertThat(secondTurn.conversation().status()).isEqualTo("backend_action_ready");
        assertThat(secondTurn.backendActionDraft().status()).isEqualTo("backend_action_ready");
        assertThat(secondTurn.backendActionDraft().actionType()).isEqualTo("collection.trash_by_name_contains");
        assertThat(secondTurn.backendActionDraft().method()).isEqualTo("POST");
        assertThat(secondTurn.backendActionDraft().path()).isEqualTo("/api/storage/nodes/batch/trash");
        assertThat(secondTurn.backendActionDraft().body()).containsEntry("nodeIds", List.of(801L, 802L));
        assertThat(secondTurn.backendActionDraft().targetCandidate()).isNull();
        assertThat(secondTurn.actionPlan().status()).isEqualTo("ready_to_execute");
        assertThat(secondTurn.actionPlan().steps().getFirst().status()).isEqualTo("ready");
        assertThat(previewPort.calls).isEqualTo(1);
    }

    @Test
    void legacyCollectionConfirmationUsesFullReviewedSnapshotWithoutRescanning() {
        List<CandidateItem> candidates = java.util.stream.LongStream.rangeClosed(1, 25)
                .mapToObj(id -> new CandidateItem(
                        800L + id,
                        null,
                        "测试-" + id + ".txt",
                        "FILE",
                        10L,
                        "txt",
                        "text/plain",
                        ""
                ))
                .toList();
        PreviewPort previewPort = new PreviewPort(candidates, candidates.size(), true);
        AssistantConversationService service = conversationServiceWith(
                request -> {
                    throw new AssertionError("collection delete should not call single-candidate search");
                },
                previewPort
        );

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "把名字带有测试的文件全部删除",
                ""
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(firstTurn.actionPlan().bindings().get("sourceCollection").candidates()).hasSize(20);
        assertThat(firstTurn.actionPlan().bindings().get("sourceCollection").count()).isEqualTo(25);
        assertThat(secondTurn.backendActionDraft().body().get("nodeIds"))
                .asList()
                .hasSize(25);
        assertThat(previewPort.calls).isEqualTo(1);
    }

    @Test
    void extensionMoveBuildsCollectionMovePlanWithTargetFolderBinding() {
        SingleCandidateSearchPort port = new SingleCandidateSearchPort(902L, "归档");
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(811L, null, "方案.pdf", "FILE", 120L, "pdf", "application/pdf", "")
        ), 1, true);
        AssistantConversationService service = conversationServiceWith(port, previewPort);

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "把后缀 pdf 的文件全部移动到归档文件夹",
                ""
        ), "Bearer token");

        ActionPlan plan = response.actionPlan();
        ActionPlanBinding sourceCollection = plan.bindings().get("sourceCollection");
        ActionPlanBinding targetParent = plan.bindings().get("targetParent");

        assertThat(response.intentId()).isEqualTo("collection_move_by_extension");
        assertThat(port.lastRequest.candidateType()).isEqualTo("FOLDER");
        assertThat(port.lastRequest.query()).isEqualTo("归档文件夹");
        assertThat(plan.planKind()).isEqualTo("collection");
        assertThat(plan.actionType()).isEqualTo("collection.move_by_extension");
        assertThat(plan.status()).isEqualTo("collection_review_required");
        assertThat(response.conversation().status()).isEqualTo("collection_review_required");
        assertThat(previewPort.lastRequest.filter()).containsEntry("extension", "PDF");
        assertThat(sourceCollection.filter()).containsEntry("extension", "PDF");
        assertThat(sourceCollection.status()).isEqualTo("resolved");
        assertThat(sourceCollection.candidates()).hasSize(1);
        assertThat(sourceCollection.count()).isEqualTo(1);
        assertThat(targetParent.selectedCandidate().nodeId()).isEqualTo(902L);
        assertThat(plan.steps().getFirst().action()).isEqualTo("node.batch_move");
        assertThat(plan.steps().getFirst().params())
                .containsEntry("nodeIds", "$bindings.sourceCollection.nodeIds")
                .containsEntry("parentId", 902L);
    }

    @Test
    void directExtensionMovePhraseBuildsCollectionMovePlan() {
        SingleCandidateSearchPort port = new SingleCandidateSearchPort(903L, "资料");
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(812L, null, "合同.pdf", "FILE", 120L, "pdf", "application/pdf", "")
        ), 1, true);
        AssistantConversationService service = conversationServiceWith(port, previewPort);

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "把 pdf 文件移动到资料文件夹",
                ""
        ), "Bearer token");

        ActionPlan plan = response.actionPlan();
        ActionPlanBinding sourceCollection = plan.bindings().get("sourceCollection");
        ActionPlanBinding targetParent = plan.bindings().get("targetParent");

        assertThat(response.intentId()).isEqualTo("collection_move_by_extension");
        assertThat(response.entities()).containsEntry("extension", "PDF");
        assertThat(response.entities()).containsEntry("target_folder", "资料文件夹");
        assertThat(port.lastRequest.candidateType()).isEqualTo("FOLDER");
        assertThat(port.lastRequest.query()).isEqualTo("资料文件夹");
        assertThat(plan.actionType()).isEqualTo("collection.move_by_extension");
        assertThat(plan.status()).isEqualTo("collection_review_required");
        assertThat(previewPort.lastRequest.filter()).containsEntry("extension", "PDF");
        assertThat(sourceCollection.candidates()).hasSize(1);
        assertThat(targetParent.selectedCandidate().nodeId()).isEqualTo(903L);
    }

    @Test
    void confirmCollectionMoveBuildsBatchMoveDraft() {
        SingleCandidateSearchPort port = new SingleCandidateSearchPort(902L, "归档");
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(811L, null, "方案.pdf", "FILE", 120L, "pdf", "application/pdf", "")
        ), 1, true);
        AssistantConversationService service = conversationServiceWith(port, previewPort);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "把后缀 pdf 的文件全部移动到归档文件夹",
                ""
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(secondTurn.nextAction()).isEqualTo("handoff_to_backend");
        assertThat(secondTurn.conversation().status()).isEqualTo("backend_action_ready");
        assertThat(secondTurn.backendActionDraft().status()).isEqualTo("backend_action_ready");
        assertThat(secondTurn.backendActionDraft().actionType()).isEqualTo("collection.move_by_extension");
        assertThat(secondTurn.backendActionDraft().method()).isEqualTo("PUT");
        assertThat(secondTurn.backendActionDraft().path()).isEqualTo("/api/storage/nodes/batch/move");
        assertThat(secondTurn.backendActionDraft().body())
                .containsEntry("nodeIds", List.of(811L))
                .containsEntry("parentId", 902L);
        assertThat(secondTurn.backendActionDraft().targetCandidate().nodeId()).isEqualTo(902L);
        assertThat(secondTurn.actionPlan().status()).isEqualTo("ready_to_execute");
        assertThat(secondTurn.actionPlan().steps().getFirst().status()).isEqualTo("ready");
        assertThat(previewPort.calls).isEqualTo(1);
    }

    @Test
    void categoryMoveBuildsExecutableBatchMoveDraft() {
        SingleCandidateSearchPort port = new SingleCandidateSearchPort(920L, "图片目录");
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(921L, null, "照片.jpg", "FILE", 120L, "jpg", "image/jpeg", ""),
                new CandidateItem(922L, null, "截图.png", "FILE", 80L, "png", "image/png", "")
        ), 2, true);
        AssistantConversationService service = conversationServiceWith(port, previewPort);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "把所有图片移动到图片目录",
                ""
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(firstTurn.intentId()).isEqualTo("collection_move_by_category");
        assertThat(firstTurn.actionPlan().actionType()).isEqualTo("collection.move_by_category");
        assertThat(firstTurn.actionPlan().bindings().get("sourceCollection").filter())
                .containsEntry("category", "图片");
        assertThat(secondTurn.backendActionDraft().status()).isEqualTo("backend_action_ready");
        assertThat(secondTurn.backendActionDraft().body())
                .containsEntry("nodeIds", List.of(921L, 922L))
                .containsEntry("parentId", 920L);
    }

    @Test
    void batchRenameConfirmationContainsCompleteOldToNewMapping() {
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(931L, null, "合同.pdf", "FILE", 120L, "pdf", "application/pdf", ""),
                new CandidateItem(932L, null, "合同附件", "FOLDER", 0L, "", "", "")
        ), 2, true);
        AssistantConversationService service = conversationServiceWith(
                request -> {
                    throw new AssertionError("batch rename should not use single candidate binding");
                },
                previewPort
        );

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "将名称带有合同的文件或文件夹统一在头部加上归档-",
                ""
        ), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(firstTurn.intentId()).isEqualTo("collection_rename_add_prefix");
        assertThat(firstTurn.actionPlan().bindings().get("sourceCollection").candidates()).hasSize(2);
        assertThat(secondTurn.backendActionDraft().status()).isEqualTo("backend_action_ready");
        assertThat(secondTurn.backendActionDraft().path()).isEqualTo("/api/storage/nodes/batch/rename");
        assertThat(secondTurn.backendActionDraft().body().get("items")).isEqualTo(List.of(
                Map.of("nodeId", 931L, "name", "归档-合同.pdf"),
                Map.of("nodeId", 932L, "name", "归档-合同附件")
        ));
    }

    @Test
    void incompleteCollectionPreviewBlocksCollectionReview() {
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(821L, null, "测试-扫描内.txt", "FILE", 12L, "txt", "text/plain", "")
        ), 50, false);
        AssistantConversationService service = conversationServiceWith(
                request -> {
                    throw new AssertionError("collection delete should not call single-candidate search");
                },
                previewPort
        );

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "把名字带有测试的文件全部删除",
                ""
        ), "Bearer token");

        ActionPlanBinding sourceCollection = response.actionPlan().bindings().get("sourceCollection");

        assertThat(response.actionPlan().status()).isEqualTo("binding_required");
        assertThat(response.conversation().status()).isEqualTo("waiting_for_collection_preview");
        assertThat(sourceCollection.status()).isEqualTo("unresolved");
        assertThat(sourceCollection.candidates()).hasSize(1);
        assertThat(sourceCollection.count()).isEqualTo(50);
        assertThat(response.actionPlan().messages()).extracting(ActionPlanMessage::code)
                .contains("preview_incomplete");
    }

    @Test
    void confirmedActionWithoutCandidateNodeIdDoesNotBuildBackendDraft() {
        AssistantConversationService service = conversationServiceWith(request -> new CandidateBindingResult(
                "single_candidate",
                "test",
                request.query(),
                request.candidateType(),
                List.of(new CandidateItem(null, null, "临时截图.png", "FILE", 0L, "png", "image/png", "")),
                "已匹配到 1 个候选，等待用户确认。"
        ));

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest("删除临时截图", ""), "Bearer token");
        IntentRecognitionResponse secondTurn = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer token");

        assertThat(secondTurn.nextAction()).isEqualTo("wait_for_user_confirmation");
        assertThat(secondTurn.conversation().status()).isEqualTo("waiting_for_user_confirmation");
        assertThat(secondTurn.backendActionDraft().status()).isEqualTo("missing_candidate_fields");
        assertThat(secondTurn.backendActionDraft().path()).isBlank();
    }

    @Test
    void scopedFolderChildrenMoveBindsSourceCollectionAndDestinationIndependently() {
        CandidateSearchPort folderPort = request -> {
            long id = "sourceFolder".equals(request.queryRole()) ? 801L : 902L;
            String name = "sourceFolder".equals(request.queryRole()) ? "测试目录" : "文件记录";
            String path = "/" + name;
            CandidateItem folder = new CandidateItem(id, null, name, "FOLDER", 0L, "", "", "")
                    .withPath(path, List.of());
            return new CandidateBindingResult(
                    "single_candidate",
                    "test",
                    request.query(),
                    "FOLDER",
                    List.of(folder),
                    "已唯一定位目录。"
            );
        };
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(811L, 801L, "报告一.pdf", "FILE", 10L, "pdf", "application/pdf", ""),
                new CandidateItem(812L, 801L, "报告二.docx", "FILE", 20L, "docx", "application/docx", "")
        ), 2, true);
        AssistantConversationService service = conversationServiceWith(folderPort, previewPort);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "将测试目录中的所有文件移动到文件记录",
                "",
                scopedClientContext()
        ), "Bearer scoped-user");
        IntentRecognitionResponse confirmed = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer scoped-user");

        assertThat(firstTurn.actionDraft().type()).isEqualTo("collection.move");
        assertThat(firstTurn.entities())
                .containsEntry("selector_version", "source_selector_v2")
                .containsEntry("source_folder", "测试目录")
                .containsEntry("source_node_type", "FILE")
                .containsEntry("target_folder", "文件记录");
        assertThat(previewPort.lastRequest.filter())
                .containsEntry("parentId", 801L)
                .containsEntry("nodeType", "FILE")
                .containsEntry("directChildren", true);
        assertThat(firstTurn.actionPlan().bindings()).containsKeys(
                "sourceFolder",
                "sourceCollection",
                "targetParent"
        );
        assertThat(firstTurn.actionPlan().bindings().get("sourceCollection").candidates()).hasSize(2);
        assertThat(firstTurn.actionPlan().bindings().get("sourceCollection").filter())
                .containsKeys("snapshotId", "snapshotCount");
        assertThat(confirmed.backendActionDraft().status()).isEqualTo("backend_action_ready");
        assertThat(confirmed.backendActionDraft().body())
                .containsEntry("nodeIds", List.of(811L, 812L))
                .containsEntry("parentId", 902L);
        assertThat(previewPort.calls).isEqualTo(1);
    }

    @Test
    void confirmationExecutesReviewedSnapshotWithoutRescanningOrExpandingPayload() {
        CandidateSearchPort folderPort = request -> {
            long id = "sourceFolder".equals(request.queryRole()) ? 801L : 902L;
            String name = "sourceFolder".equals(request.queryRole()) ? "测试目录" : "文件记录";
            return new CandidateBindingResult(
                    "single_candidate",
                    "test",
                    request.query(),
                    "FOLDER",
                    List.of(new CandidateItem(id, null, name, "FOLDER", 0L, "", "", "")
                            .withPath("/" + name, List.of())),
                    "已唯一定位目录。"
            );
        };
        List<CandidateItem> candidates = java.util.stream.LongStream.rangeClosed(1, 25)
                .mapToObj(id -> new CandidateItem(
                        800L + id,
                        801L,
                        "文件" + id + ".txt",
                        "FILE",
                        10L,
                        "txt",
                        "text/plain",
                        ""
                ))
                .toList();
        PreviewPort previewPort = new PreviewPort(candidates, candidates.size(), true);
        AssistantConversationService service = conversationServiceWith(folderPort, previewPort);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "将测试目录中的所有文件移动到文件记录",
                "",
                scopedClientContext()
        ), "Bearer scoped-user");
        IntentRecognitionResponse confirmed = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId()
        ), "Bearer scoped-user");

        assertThat(firstTurn.candidateBinding().candidates()).hasSize(20);
        assertThat(firstTurn.actionPlan().bindings().get("sourceCollection").candidates()).hasSize(20);
        assertThat(firstTurn.actionPlan().bindings().get("sourceCollection").count()).isEqualTo(25);
        assertThat(confirmed.backendActionDraft().body().get("nodeIds"))
                .asList()
                .hasSize(25);
        assertThat(previewPort.calls).isEqualTo(1);
    }

    @Test
    void folderChildrenDeleteUsesAllDirectFilesInsteadOfForcingSingleSelection() {
        CandidateSearchPort folderPort = request -> new CandidateBindingResult(
                "single_candidate",
                "test",
                request.query(),
                "FOLDER",
                List.of(new CandidateItem(801L, null, "测试目录", "FOLDER", 0L, "", "", "")
                        .withPath("/测试目录", List.of())),
                "已唯一定位目录。"
        );
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(811L, 801L, "文件一.txt", "FILE", 10L, "txt", "text/plain", ""),
                new CandidateItem(812L, 801L, "文件二.txt", "FILE", 20L, "txt", "text/plain", "")
        ), 2, true);
        AssistantConversationService service = conversationServiceWith(folderPort, previewPort);

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "删除测试目录里的全部文件",
                "",
                scopedClientContext()
        ), "Bearer scoped-user");

        assertThat(response.actionDraft().type()).isEqualTo("collection.trash_scoped");
        assertThat(response.actionPlan().status()).isEqualTo("collection_review_required");
        assertThat(response.candidateBinding().status()).isEqualTo("search_results_ready");
        assertThat(response.actionPlan().bindings().get("sourceCollection").count()).isEqualTo(2);
        assertThat(response.actionPlan().bindings().get("sourceCollection").filter())
                .containsEntry("parentId", 801L)
                .containsEntry("nodeType", "FILE");
    }

    @Test
    void currentFolderCollectionUsesAuthenticatedClientLocationWithoutCandidateSearch() {
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(811L, 850L, "文件一.txt", "FILE", 10L, "txt", "text/plain", "")
        ), 1, true);
        CandidateSearchPort searchPort = request -> {
            throw new AssertionError("当前目录不应退化为名称搜索");
        };
        AssistantConversationService service = conversationServiceWith(searchPort, previewPort);
        AssistantClientContext clientContext = new AssistantClientContext(
                850L,
                "/测试目录",
                Map.of(),
                "action_bridge_v2",
                List.of("collection.trash_scoped")
        );

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "删除当前目录下所有文件",
                "",
                clientContext
        ), "Bearer scoped-user");

        assertThat(response.actionDraft().type()).isEqualTo("collection.trash_scoped");
        assertThat(response.entities())
                .containsEntry("source_kind", CollectionOperationSelectorResolver.SOURCE_CURRENT_FOLDER)
                .containsEntry("source_parent_id", 850L);
        assertThat(previewPort.lastRequest.filter()).containsEntry("parentId", 850L);
    }

    @Test
    void rootFileAndFolderUnionUsesScopedSnapshotAndRevalidatedBackendDraft() {
        List<CandidateItem> candidates = List.of(
                new CandidateItem(811L, null, "根文件.txt", "FILE", 10L, "txt", "text/plain", "2026-08-14T08:00:00+08:00"),
                new CandidateItem(812L, null, "资料", "FOLDER", 0L, "", "", "2026-08-14T08:00:00+08:00")
        );
        CollectionPreviewPort previewPort = request -> {
            Map<String, Object> filter = new LinkedHashMap<>(request.filter());
            filter.put("scopeFingerprint", "scope-hash");
            filter.put("impactFingerprint", "impact-hash");
            filter.put("selectedFileCount", 1);
            filter.put("selectedFolderCount", 1);
            filter.put("descendantCount", 3);
            filter.put("impactCount", 5);
            filter.put("expectedImpactCount", 5);
            filter.put("sourceParentId", "");
            filter.put("sourceRoot", true);
            return new CollectionPreviewResult(
                    "preview_ready",
                    "scoped-trash-test",
                    filter,
                    candidates,
                    candidates.size(),
                    true,
                    "已生成完整影响预览。"
            );
        };
        AssistantConversationService service = conversationServiceWith(request -> CandidateBindingResult.skipped("unused", ""), previewPort);

        IntentRecognitionResponse firstTurn = service.plan(new AssistantPlanRequest(
                "删除根目录下所有文件和文件夹",
                "",
                scopedClientContext()
        ), "Bearer scoped-user");
        IntentRecognitionResponse confirmed = service.plan(new AssistantPlanRequest(
                "确认",
                firstTurn.conversation().conversationId(),
                scopedClientContext()
        ), "Bearer scoped-user");

        assertThat(firstTurn.actionDraft().type()).isEqualTo("collection.trash_scoped");
        assertThat(firstTurn.semanticFrame().operation()).isEqualTo("DELETE");
        assertThat(firstTurn.semanticFrame().query().mode()).isEqualTo("COLLECTION");
        assertThat(firstTurn.semanticFrame().scope().type()).isEqualTo("ROOT");
        assertThat(firstTurn.entities())
                .containsEntry("selector_version", "source_selector_v2")
                .containsEntry("source_kind", CollectionOperationSelectorResolver.SOURCE_ROOT)
                .containsEntry("source_node_type", "ANY");
        assertThat(firstTurn.entities().get("source_node_types")).asList().containsExactly("FILE", "FOLDER");
        assertThat(firstTurn.actionPlan().summary()).contains("1 个文件").contains("1 个文件夹");
        assertThat(firstTurn.actionPlan().messages()).extracting(ActionPlanMessage::code)
                .contains("folder_subtree_will_be_trashed");
        assertThat(confirmed.backendActionDraft().status()).isEqualTo("backend_action_ready");
        assertThat(confirmed.backendActionDraft().path()).isEqualTo("/api/storage/nodes/batch/trash/scoped");
        assertThat(confirmed.backendActionDraft().body())
                .containsEntry("nodeIds", List.of(811L, 812L))
                .containsEntry("scopeFingerprint", "scope-hash")
                .containsEntry("impactFingerprint", "impact-hash")
                .containsEntry("expectedImpactCount", 5)
                .containsEntry("root", true);
    }

    @Test
    void scopedRootDeletionFailsClosedForClientWithoutNewActionContract() {
        IntentRecognitionResponse response = conversationService.plan(new AssistantPlanRequest(
                "删除根目录下所有文件和文件夹",
                ""
        ));

        assertThat(response.intentId()).isEqualTo("fallback");
        assertThat(response.nextAction()).isEqualTo("ask_clarification");
        assertThat(response.actionDraft().type()).isEqualTo("none");
        assertThat(response.reason()).isEqualTo("capability_boundary:client_action_contract_outdated");
        assertThat(response.backendActionDraft().status()).isEqualTo("clarification_required");
    }

    @Test
    void scopedContinuationCannotRestoreAnActionTheClientExplicitlyDoesNotSupport() {
        var previews = new PreviewPort(List.of(
                new CandidateItem(811L, null, "示例.pdf", "FILE", 10L, "pdf", "", "")
        ), 1, true);
        var service = conversationServiceWith(request -> CandidateBindingResult.skipped("test_skipped", ""), previews);
        var first = service.plan(new AssistantPlanRequest("删除根目录下所有文件和文件夹", "", scopedClientContext()), "Bearer test");
        assertThat(first.actionPlan().status()).isEqualTo("collection_review_required");
        var downgraded = new AssistantClientContext(null, "/", Map.of(), "action_plan_v2", List.of("folder.create"));
        var blocked = service.plan(new AssistantPlanRequest("确认", first.conversation().conversationId(), downgraded), "Bearer test");
        assertThat(blocked.reason()).isEqualTo("capability_boundary:client_action_contract_outdated");
        assertThat(blocked.actionDraft().type()).isEqualTo("none");
        assertThat(blocked.actionPlan().steps()).isEmpty();
        assertThat(blocked.backendActionDraft().executableByBackend()).isFalse();
        assertThat(previews.calls).isEqualTo(1);
    }

    @Test
    void rootNodeAndUnscopedCollectionDeletionFailClosed() {
        IntentRecognitionResponse rootNode = conversationService.plan(new AssistantPlanRequest("删除根目录", ""));
        IntentRecognitionResponse unscoped = conversationService.plan(new AssistantPlanRequest("删除所有文件和文件夹", ""));

        assertThat(rootNode.nextAction()).isEqualTo("ask_clarification");
        assertThat(rootNode.actionDraft().type()).isEqualTo("none");
        assertThat(rootNode.assistantText()).contains("根目录本身不能删除");
        assertThat(unscoped.nextAction()).isEqualTo("ask_clarification");
        assertThat(unscoped.actionDraft().type()).isEqualTo("none");
        assertThat(unscoped.assistantText()).contains("目录范围");
    }

    @Test
    void scopedCollectionParserAcceptsOmittedConnectorAndColloquialQuantifier() {
        CandidateSearchPort folderPort = request -> {
            long id = "sourceFolder".equals(request.queryRole()) ? 801L : 902L;
            String name = "sourceFolder".equals(request.queryRole()) ? "测试目录" : "文件记录";
            return new CandidateBindingResult(
                    "single_candidate",
                    "test",
                    request.query(),
                    "FOLDER",
                    List.of(new CandidateItem(id, null, name, "FOLDER", 0L, "", "", "")
                            .withPath("/" + name, List.of())),
                    "已唯一定位目录。"
            );
        };
        PreviewPort previewPort = new PreviewPort(List.of(
                new CandidateItem(811L, 801L, "文件一.txt", "FILE", 10L, "txt", "text/plain", ""),
                new CandidateItem(812L, 801L, "文件二.txt", "FILE", 20L, "txt", "text/plain", "")
        ), 2, true);
        AssistantConversationService service = conversationServiceWith(folderPort, previewPort);

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "把测试目录所有文件全移动到文件记录吧",
                "",
                scopedClientContext()
        ), "Bearer scoped-user");

        assertThat(response.actionDraft().type()).isEqualTo("collection.move");
        assertThat(response.entities())
                .containsEntry("source_folder", "测试目录")
                .containsEntry("source_node_type", "FILE")
                .containsEntry("target_folder", "文件记录");
        assertThat(response.actionPlan().bindings().get("sourceCollection").count()).isEqualTo(2);
    }

    @Test
    void previousResultSetCanBeDeletedAsACollection() {
        CandidateSearchPort searchPort = request -> new CandidateBindingResult(
                "search_results_ready",
                "test",
                request.query(),
                "FILE",
                List.of(
                        new CandidateItem(811L, 801L, "文件一.txt", "FILE", 10L, "txt", "text/plain", ""),
                        new CandidateItem(812L, 801L, "文件二.txt", "FILE", 20L, "txt", "text/plain", "")
                ),
                "已找到两个文件。"
        );
        AssistantConversationService service = conversationServiceWith(searchPort);
        IntentRecognitionResponse search = service.plan(
                new AssistantPlanRequest("查找测试文件", ""),
                "Bearer scoped-user"
        );

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "删除刚才列出的全部文件",
                search.conversation().conversationId(),
                scopedClientContext()
        ), "Bearer scoped-user");

        assertThat(response.actionDraft().type()).isEqualTo("collection.trash");
        assertThat(response.entities()).containsEntry("source_kind", "PREVIOUS_RESULTS");
        assertThat(response.actionPlan().bindings().get("sourceCollection").count()).isEqualTo(2);
        assertThat(response.nextAction()).isEqualTo("wait_for_user_confirmation");
    }

    @Test
    void previousResultPronounCanBeDeletedAsACompleteCollection() {
        CandidateSearchPort searchPort = request -> new CandidateBindingResult(
                "search_results_ready",
                "test",
                request.query(),
                "FILE",
                List.of(
                        new CandidateItem(811L, 801L, "文件一.txt", "FILE", 10L, "txt", "text/plain", ""),
                        new CandidateItem(812L, 801L, "文件二.txt", "FILE", 20L, "txt", "text/plain", "")
                ),
                "已找到两个文件。"
        );
        AssistantConversationService service = conversationServiceWith(searchPort);
        IntentRecognitionResponse search = service.plan(
                new AssistantPlanRequest("查找测试文件", ""),
                "Bearer scoped-user"
        );

        IntentRecognitionResponse response = service.plan(new AssistantPlanRequest(
                "把它们全删了",
                search.conversation().conversationId(),
                scopedClientContext()
        ), "Bearer scoped-user");

        assertThat(response.actionDraft().type()).isEqualTo("collection.trash");
        assertThat(response.entities()).containsEntry("source_kind", "PREVIOUS_RESULTS");
        assertThat(response.actionPlan().bindings().get("sourceCollection").count()).isEqualTo(2);
    }

    @Test
    void previousResultPronounWithoutContextFailsClosed() {
        IntentRecognitionResponse response = conversationService.plan(new AssistantPlanRequest(
                "把它们全删了",
                "",
                scopedClientContext()
        ), "Bearer scoped-user");

        assertThat(response.nextAction()).isEqualTo("ask_clarification");
        assertThat(response.backendActionDraft().status()).isNotEqualTo("backend_action_ready");
        assertThat(response.actionPlan().status()).isEqualTo("binding_required");
        assertThat(response.assistantText()).contains("没有可处理").contains("不会执行");
    }

    @Test
    void ambiguousClearAndRecursiveScopesFailClosedWithGuidance() {
        IntentRecognitionResponse clear = conversationService.plan(new AssistantPlanRequest("清空测试目录", ""));
        IntentRecognitionResponse recursive = conversationService.plan(new AssistantPlanRequest(
                "删除测试目录中包含子文件夹的所有文件",
                ""
        ));

        assertThat(clear.nextAction()).isEqualTo("ask_clarification");
        assertThat(clear.actionDraft().type()).isEqualTo("none");
        assertThat(clear.assistantText()).contains("文件").contains("子文件夹");
        assertThat(recursive.nextAction()).isEqualTo("ask_clarification");
        assertThat(recursive.actionDraft().type()).isEqualTo("none");
        assertThat(recursive.assistantText()).contains("当前层").contains("所有子目录");
    }

    @Test
    void unsupportedExclusionConstraintGetsTargetedGuidance() {
        IntentRecognitionResponse response = conversationService.plan(new AssistantPlanRequest(
                "删除测试目录中的所有文件，除了 PDF",
                "",
                scopedClientContext()
        ));

        assertThat(response.nextAction()).isEqualTo("ask_clarification");
        assertThat(response.actionDraft().type()).isEqualTo("none");
        assertThat(response.assistantText()).contains("排除条件").contains("除了/排除");
    }

    @Test
    void unsupportedTemporalConstraintPreservesMutationSemanticsWithoutCreatingAnAction() {
        IntentRecognitionResponse response = conversationService.plan(new AssistantPlanRequest(
                "把昨天修改的文档移到归档区",
                ""
        ));

        assertThat(response.intentId()).isEqualTo("node_move");
        assertThat(response.reason()).isEqualTo("non_executable_guard:unsupported_temporal_constraint");
        assertThat(response.semanticFrame().operation()).isEqualTo("MOVE");
        assertThat(response.entities()).containsEntry("target_folder", "归档区");
        assertThat(response.actionDraft().type()).isEqualTo("none");
        assertThat(response.backendActionDraft().status()).isNotEqualTo("backend_action_ready");
        assertThat(response.assistantText()).contains("时间").contains("明确文件名");
    }

    @Test
    void unsupportedSizeConstraintPreservesShareSemanticsWithoutCreatingAnAction() {
        IntentRecognitionResponse response = conversationService.plan(new AssistantPlanRequest(
                "为10MB到50MB的文档生成分享链接",
                ""
        ));

        assertThat(response.intentId()).isEqualTo("file_share");
        assertThat(response.reason()).isEqualTo("non_executable_guard:unsupported_size_constraint");
        assertThat(response.semanticFrame().operation()).isEqualTo("SHARE");
        assertThat(response.actionDraft().type()).isEqualTo("none");
        assertThat(response.backendActionDraft().status()).isNotEqualTo("backend_action_ready");
        assertThat(response.assistantText()).contains("文件大小").contains("明确文件名");
    }

    @Test
    void conversationContextCannotBeReusedAcrossAuthorizationIdentities() {
        SingleCandidateSearchPort port = new SingleCandidateSearchPort(701L, "临时截图.png");
        AssistantConversationService service = conversationServiceWith(port);

        IntentRecognitionResponse firstTurn = service.plan(
                new AssistantPlanRequest("删除临时截图", ""),
                "Bearer user-a"
        );
        IntentRecognitionResponse otherUserTurn = service.plan(
                new AssistantPlanRequest("确认", firstTurn.conversation().conversationId()),
                "Bearer user-b"
        );

        assertThat(otherUserTurn.conversation().conversationId())
                .isNotEqualTo(firstTurn.conversation().conversationId());
        assertThat(otherUserTurn.backendActionDraft().status()).isNotEqualTo("backend_action_ready");
    }

    private static AssistantClientContext scopedClientContext() {
        return new AssistantClientContext(
                null,
                "/",
                Map.of(),
                "action_bridge_v2",
                List.of("collection.move", "collection.trash", "collection.trash_scoped")
        );
    }

    private static class MultipleCandidateSearchPort implements CandidateSearchPort {
        private int calls;

        @Override
        public CandidateBindingResult search(CandidateSearchRequest request) {
            calls++;
            return new CandidateBindingResult(
                    "multiple_candidates",
                    "test",
                    request.query(),
                    request.candidateType(),
                    List.of(
                            new CandidateItem(101L, null, "临时截图-old.png", "FILE", 12L, "png", "image/png", ""),
                            new CandidateItem(102L, null, "临时截图-new.png", "FILE", 34L, "png", "image/png", "")
                    ),
                    "匹配到多个候选，需要用户选择。"
            );
        }
    }

    private static class SearchResultsPort implements CandidateSearchPort {
        private int calls;

        @Override
        public CandidateBindingResult search(CandidateSearchRequest request) {
            calls++;
            return new CandidateBindingResult(
                    "search_results_ready",
                    "test",
                    request.query(),
                    request.candidateType(),
                    List.of(
                            new CandidateItem(201L, null, "合同-2026.docx", "FILE", 56L, "docx", "application/docx", ""),
                            new CandidateItem(202L, null, "合同扫描件.pdf", "FILE", 78L, "pdf", "application/pdf", "")
                    ),
                    "已匹配到 2 个候选，可展示给用户。"
            );
        }
    }

    private static class SingleSearchResultPort implements CandidateSearchPort {
        private final CandidateItem candidate;
        private int calls;

        private SingleSearchResultPort(CandidateItem candidate) {
            this.candidate = candidate;
        }

        @Override
        public CandidateBindingResult search(CandidateSearchRequest request) {
            calls++;
            return new CandidateBindingResult(
                    "search_results_ready",
                    "test",
                    request.query(),
                    request.candidateType(),
                    List.of(candidate),
                    "已匹配到 1 个候选，可展示给用户。"
            );
        }
    }

    private static class NoCandidateSearchPort implements CandidateSearchPort {
        private CandidateSearchRequest lastRequest;

        @Override
        public CandidateBindingResult search(CandidateSearchRequest request) {
            lastRequest = request;
            return new CandidateBindingResult(
                    "no_candidates",
                    "test",
                    request.query(),
                    request.candidateType(),
                    List.of(),
                    "未匹配到候选文件或目录，可调整线索后重新检索。"
            );
        }
    }

    private static class PreviewPort implements CollectionPreviewPort {
        private final List<CandidateItem> candidates;
        private final int totalCount;
        private final boolean exactCount;
        private int calls;
        private CollectionPreviewRequest lastRequest;

        private PreviewPort(List<CandidateItem> candidates, int totalCount, boolean exactCount) {
            this.candidates = candidates;
            this.totalCount = totalCount;
            this.exactCount = exactCount;
        }

        @Override
        public CollectionPreviewResult preview(CollectionPreviewRequest request) {
            calls++;
            this.lastRequest = request;
            String status = totalCount == 0 ? "no_candidates" : exactCount ? "preview_ready" : "preview_incomplete";
            return new CollectionPreviewResult(
                    status,
                    "test",
                    request.filter(),
                    candidates,
                    totalCount,
                    exactCount,
                    "preview"
            );
        }
    }

    private static class SingleCandidateSearchPort implements CandidateSearchPort {
        private final long nodeId;
        private final String name;
        private CandidateSearchRequest lastRequest;

        private SingleCandidateSearchPort(long nodeId, String name) {
            this.nodeId = nodeId;
            this.name = name;
        }

        @Override
        public CandidateBindingResult search(CandidateSearchRequest request) {
            this.lastRequest = request;
            return new CandidateBindingResult(
                    "single_candidate",
                    "test",
                    request.query(),
                    request.candidateType(),
                    List.of(new CandidateItem(nodeId, null, name, request.candidateType(), 0L, "", "", "")),
                    "已匹配到 1 个候选，等待用户确认。"
            );
        }
    }
}
