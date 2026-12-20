package com.alicia.cloudstorage.rag.assistant;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class NamePredicateParserTest {

    @Test
    void normalizesColloquialContainsOperatorsIntoTheSamePredicate() {
        Map<String, String> cases = Map.of(
                "删除名称带测试的文件", "FILE",
                "删除名称带有测试的文件", "FILE",
                "删除名称含测试的文件", "FILE",
                "删除名称包含测试的文件", "FILE",
                "删除名称包含有测试的文件", "FILE",
                "删除名字里有测试的文件", "FILE",
                "删除名字带着测试的文件", "FILE",
                "删除文件名中带测试的文件", "FILE",
                "删除名称带测试的文件夹", "FOLDER",
                "删除名称带测试的文件或文件夹", "ANY"
        );

        cases.forEach((message, resultType) -> {
            NamePredicateParser.NamePredicate predicate = NamePredicateParser.parse(message).orElseThrow();

            assertThat(predicate.value()).as(message).isEqualTo("测试");
            assertThat(predicate.resultType()).as(message).isEqualTo(resultType);
        });
    }

    @Test
    void doesNotTreatAnExactNameLabelAsACollectionPredicate() {
        assertThat(NamePredicateParser.parse("删除名为名称带测试的文件")).isEmpty();
    }

    @Test
    void recognizesQuotedNamesAfterPlainEqualityInSearches() {
        for (String message : new String[]{
                "搜文件名是『别改名  凭单.pdf』的文件。",
                "检索名称就是“别改名  凭单.pdf”的文件。"
        }) {
            var predicate = NamePredicateParser.parseSearch(message).orElseThrow();

            assertThat(predicate.mode()).isEqualTo("NAME_EXACT");
            assertThat(predicate.value()).isEqualTo("别改名  凭单.pdf");
            assertThat(predicate.resultType()).isEqualTo("FILE");
        }
        assertThat(NamePredicateParser.parseSearch("搜文件名是未加引号.pdf的文件。")).isEmpty();
    }

    @Test
    void recognizesQuotedEqualityUsingWeiForFilesAndFolders() {
        for (String message : new String[]{
                "查找文件名为『归档  索引.txt』的文件。",
                "只在『/交接区』检索名称为《归档  索引.txt》的文件。",
                "搜索文件的名称为“归档  索引.txt”的文件。"
        }) {
            var predicate = NamePredicateParser.parseSearch(message).orElseThrow();
            assertThat(predicate.mode()).as(message).isEqualTo("NAME_EXACT");
            assertThat(predicate.value()).as(message).isEqualTo("归档  索引.txt");
            assertThat(predicate.resultType()).as(message).isEqualTo("FILE");
        }
        var folder = NamePredicateParser.parseSearch("查找名称为『交接区』的文件夹。").orElseThrow();
        assertThat(folder.mode()).isEqualTo("NAME_EXACT");
        assertThat(folder.value()).isEqualTo("交接区");
        assertThat(folder.resultType()).isEqualTo("FOLDER");
    }

    @Test
    void keepsEqualityWordsInsideLiteralNames() {
        var predicate = NamePredicateParser.parseSearch("查找文件名为『名称为“甲组”  索引.txt』的文件。").orElseThrow();
        assertThat(predicate.value()).isEqualTo("名称为“甲组”  索引.txt");
        assertThat(NamePredicateParser.parseSearch("查找『名称为《交接区》』这个文件。")).isEmpty();
        assertThat(NamePredicateParser.parseSearch("文件名为未加引号.txt")).isEmpty();
    }

    @Test
    void preservesSpacesAndParticlesInsideQuotedPredicateValues() {
        NamePredicateParser.NamePredicate predicate = NamePredicateParser
                .parse("删除名称包含“我的 项目”的文件")
                .orElseThrow();

        assertThat(predicate.value()).isEqualTo("我的 项目");
        assertThat(predicate.resultType()).isEqualTo("FILE");
    }
}
