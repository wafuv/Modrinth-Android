package com.wafuv.modrinth.ui;

import io.noties.markwon.syntax.Prism4jThemeDarkula;
import io.noties.markwon.syntax.Prism4jThemeDefault;
import io.noties.markwon.syntax.SyntaxHighlightPlugin;
import io.noties.prism4j.Prism4j;
import io.noties.prism4j.annotations.PrismBundle;

@PrismBundle(
    includeAll = true,
    grammarLocatorClassName = ".MarkdownGrammars"
)
final class MarkdownSyntax {
    private MarkdownSyntax() {}

    static SyntaxHighlightPlugin plugin(boolean dark) {
        return SyntaxHighlightPlugin.create(new Prism4j(new MarkdownGrammars()),
            dark ? Prism4jThemeDarkula.create() : Prism4jThemeDefault.create());
    }
}
