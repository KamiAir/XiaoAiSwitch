package io.github.xiaoaiswitch.core;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class LatexTextTest {
    @Test public void convertsInlineDelimitersWithoutChangingOtherText() {
        String input = "题目给出 \\(-1\\le n\\le 4\\)，所以序列起始索引 \\(n_0=-1\\)。";
        String expected = "题目给出 $-1\\le n\\le 4$，所以序列起始索引 $n_0=-1$。";
        assertEquals(expected, LatexText.normalize(input));
    }

    @Test public void convertsInlineMathAtLineStartAndAcrossLines() {
        assertEquals("$a\nb$ 后", LatexText.normalize("\\(a\nb\\) 后"));
        assertEquals("前 $x$", LatexText.normalize("前 \\(x\\)"));
    }

    @Test public void convertsDisplayDelimitersToColumnZeroBlocks() {
        String input = "DTFT:\n\n\\[\nX(e^{j\\omega})=\\sum_{n=-1}^{4} x[n]e^{-j\\omega n}\n\\]\n";
        String expected = "DTFT:\n\n$$\nX(e^{j\\omega})=\\sum_{n=-1}^{4} x[n]e^{-j\\omega n}\n$$\n";
        assertEquals(expected, LatexText.normalize(input));
    }

    @Test public void separatesDisplayBlocksFromSurroundingParagraphText() {
        assertEquals("$$\nx=1\n$$", LatexText.normalize("\\[x=1\\]"));
        assertEquals("值 \n\n$$\nx=1\n$$\n 结束", LatexText.normalize("值 \\[x=1\\] 结束"));
        assertEquals("第一行\n\n$$\nx=1\n$$\n第二行", LatexText.normalize("第一行\n\\[x=1\\]\n第二行"));
    }

    @Test public void keepsNativeDollarMathAndFencedMathBlocksUnchanged() {
        String input = "已有 $x^2$ 与\n\n$$\n\\begin{aligned}\na &= b \\\\[2pt]\n    c &= d\n\\end{aligned}\n$$\n\n和 `$` 行内。\n";
        assertEquals(input, LatexText.normalize(input));
    }

    @Test public void preservesLatexLineBreaksInsideConvertedDisplayBlock() {
        String input = "\\[\n\\begin{aligned}\na &= b \\\\[2pt]\nc &= d\n\\end{aligned}\n\\]\n";
        String expected = "$$\n\\begin{aligned}\na &= b \\\\[2pt]\nc &= d\n\\end{aligned}\n$$\n";
        assertEquals(expected, LatexText.normalize(input));
    }

    @Test public void doesNotRewriteEscapedDelimiters() {
        String escapedBlock = "\\\\[2pt]";
        assertEquals(escapedBlock, LatexText.normalize(escapedBlock));
        String escapedInline = "\\\\(x\\\\)";
        assertEquals(escapedInline, LatexText.normalize(escapedInline));
    }

    @Test public void skipsFencedCodeAndInlineCode() {
        String input = "前 `\\(code\\)` 中\n\n```\n\\(raw\\)\n\\[block\\]\n```\n\n后 \\(x\\) 完";
        String expected = "前 `\\(code\\)` 中\n\n```\n\\(raw\\)\n\\[block\\]\n```\n\n后 $x$ 完";
        assertEquals(expected, LatexText.normalize(input));
        String inlineTilde = "~`\\(a\\)`~ 与 \\(b\\)";
        assertEquals("~`\\(a\\)`~ 与 $b$", LatexText.normalize(inlineTilde));
    }

    @Test public void keepsTableStructureAndConvertsMathInCells() {
        String input = "| 列 | 值 |\n| --- | --- |\n| \\(x^2\\) | `\\(y\\)` |\n";
        String expected = "| 列 | 值 |\n| --- | --- |\n| $x^2$ | `\\(y\\)` |\n";
        assertEquals(expected, LatexText.normalize(input));
    }

    @Test public void preservesDeepSeekStyleFormulaBody() {
        String input = "答案：\n\\[\n\\boxed{X(e^{j0})=7,\\qquad X(e^{j\\pi})=-1}\n\\]\n"
                + "计算：x[-1]=2,\\ x[0]=0，且 \\(\\frac{a}{b}\\) 与 \\\\[2pt] 保持。";
        String expected = "答案：\n\n$$\n\\boxed{X(e^{j0})=7,\\qquad X(e^{j\\pi})=-1}\n$$\n"
                + "计算：x[-1]=2,\\ x[0]=0，且 $\\frac{a}{b}$ 与 \\\\[2pt] 保持。";
        assertEquals(expected, LatexText.normalize(input));
    }

    @Test public void keepsNativeDollarFormulaBodiesUnchanged() {
        String input = "代入数值：$I_{cmax}=0.8\\times(18-16)= \\boxed{1.6\\ \\text{A}}$，"
                + "以及 $\\eta=\\frac{P_o}{P_D}$。";
        assertEquals(input, LatexText.normalize(input));
    }

    @Test public void streamingMatchesFullNormalizationForEveryTwoWaySplit() {
        String sample = "开头 \\(-1\\le n\\le 4\\) 与 `\\(code\\)`。\n\n"
                + "\\[\nX(e^{j\\omega})=\\sum_{n=-1}^{4} x[n]e^{-j\\omega n}\n\\]\n\n"
                + "```\n\\(raw\\)\n\\[block\\]\n```\n\n"
                + "| a | b |\n|---|---|\n| \\(x\\) | y |\n"
                + "文字 \\\\( 不转，最后 \\(z\\)。";
        String expected = LatexText.normalize(sample);
        for (int index = 0; index <= sample.length(); index++) {
            LatexText.Stream stream = new LatexText.Stream();
            String output = stream.push(sample.substring(0, index))
                    + stream.push(sample.substring(index))
                    + stream.finish();
            assertEquals("split@" + index, expected, output);
        }
    }

    @Test public void streamingMatchesFullNormalizationForSingleCharacterChunks() {
        String sample = "甲 \\(a\\) 乙\n\n\\[\n\\begin{cases}\nx=1 \\\\[2pt]\ny=2\n\\end{cases}\n\\]\n\n```\n\\(r\\)\n```\n丙 `\\(c\\)` 丁 \\\\( 戊";
        String expected = LatexText.normalize(sample);
        LatexText.Stream stream = new LatexText.Stream();
        StringBuilder output = new StringBuilder();
        for (int index = 0; index < sample.length(); index++) {
            output.append(stream.push(String.valueOf(sample.charAt(index))));
        }
        output.append(stream.finish());
        assertEquals(expected, output.toString());
    }

    @Test public void ignoresNullAndEmptyInput() {
        assertEquals("", LatexText.normalize(null));
        assertEquals("", LatexText.normalize(""));
        LatexText.Stream stream = new LatexText.Stream();
        assertEquals("", stream.push(""));
        assertEquals("", stream.finish());
    }
}
