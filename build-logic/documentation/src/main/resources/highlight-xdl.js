/*
 * highlight.js languages for XDL, the eXtensible Data Language of Declarative Gradle: the
 * configuration language (```xdl) and the schema language (```xdls). The release notes use them
 * for their code blocks.
 *
 * Ported from `XdlLexer` and `XdlsLexer`, the Pygments lexers of https://declarative.gradle.org/,
 * in `pygments-xdl/pygments_xdl/__init__.py` of gradle/declarative-gradle, at commit
 * 5ce12aae29a6c5267f00825e84451de14a438075. Keep the rules of the two files in step.
 * The rules follow the tokens of the XDL language server, from the text only.
 *
 * Differences from the Pygments lexers:
 * - A doc comment, `///`, is a comment, and not a `String.Doc`.
 * - A namespace has no scope, because highlight.js has none for it.
 * - A reference of a doc comment is not resolved against the declarations of the code block. A
 *   path with no kind prefix and a lowercase last segment is a property, also when it names a
 *   declaration, as `[case]` for `record case`.
 */
(function () {
    const IDENT = /[A-Za-z_][A-Za-z0-9_]*/;

    const LITERALS = [
        { scope: "string", match: /r"[^"]*"/ },
        { scope: "string", match: /"(?:\\.|[^"\\\n])*"/ },
        { scope: "symbol", match: /:[A-Za-z_][\w.-]*/ },
        { scope: "number", match: /\b\d+(?:\.\d+)?\b/ }
    ];

    hljs.registerLanguage("xdl", function () {
        // After `[`, `,` or `:`, a value, which can be a block.
        const VALUE = {
            end: /[^\s\/]|\/(?!\/)/,
            returnEnd: true,
            contains: [
                { scope: "comment", match: /\/\/[^\n]*/ },
                { scope: "title.class", match: /[a-z_][\w-]*(?=\s*\{)/, endsParent: true }
            ]
        };

        return {
            name: "XDL",
            // A code block with no language is never highlighted as XDL.
            disableAutodetect: true,
            contains: [
                { scope: "comment", match: /\/\/[^\n]*/ },
                ...LITERALS,
                { scope: "literal", match: /\b(?:true|false)\b/ },
                { scope: "title.class", match: /\b[A-Z][A-Za-z0-9_]*(?=\s*\{)/ },
                // The language server colors the name of a block that is a value as a type, and the
                // name of a property as a property: in `test jupiterSuite { … }`, `jupiterSuite`
                // names a block.
                {
                    match: [/[a-z_][\w-]*/, /[ \t]+/, /[a-z_][\w-]*(?=\s*\{)/],
                    scope: { 1: "attr", 3: "title.class" }
                },
                { scope: "variable", match: /[A-Za-z_][\w-]*(?=\s*:)/ },
                { scope: "attr", match: /[a-z_][\w-]*/ },
                // An element of a list, or the value of an entry of a map, can be a block.
                { match: /[\[,:]/, starts: VALUE },
                { scope: "operator", match: /[=&]/ }
            ]
        };
    });

    hljs.registerLanguage("xdls", function () {
        // The reference forms of a schema doc comment (`docs/specs/xdls-doc-references.md` §2 in
        // gradle/xdl): `[Name]` and `[display text][Name]`, where `Name` is an optional kind prefix
        // and a dotted path, whose last segment can be the shape of a union branch, `[]` or `[:]`.
        //
        // The language server resolves the path of a reference, and colors it as what it names: a
        // root, a record, a trait, an extension or an alias as a type, and a member as a property.
        // These rules approximate it from the text. A path names a declaration when it has a kind
        // prefix or its last segment is capitalized, and a member otherwise. The language server
        // colors the path, not the brackets, the prefix or the shape.
        const SEGMENTS = "(?:[A-Za-z_][A-Za-z0-9_]*\\.)*";
        const SHAPE = /(?:\.\[:?\])?/;

        function references(open, close) {
            return [
                {
                    match: [open, /root:|extension:/, new RegExp(SEGMENTS + "[A-Za-z_][A-Za-z0-9_]*"), SHAPE, close],
                    scope: { 3: "title.class" }
                },
                {
                    match: [open, new RegExp(SEGMENTS + "[A-Z][A-Za-z0-9_]*"), SHAPE, close],
                    scope: { 2: "title.class" }
                },
                {
                    match: [open, new RegExp(SEGMENTS + "[a-z_][A-Za-z0-9_]*"), SHAPE, close],
                    scope: { 2: "attr" }
                }
            ];
        }

        const REFERENCES = [
            ...references(/\[[^\[\]\n]*\]\[/, /\](?!\()/),
            ...references(/\[/, /\](?![\[(])/)
        ];

        const FENCE = /\/\/\/[ \t]*(?:```|~~~)[^\n]*\n?/;

        // A type, after the name of a property, the `=` of an alias, `with`, `for` or `|`. Its names
        // are types, whatever their case, until a default value, a refinement or the end of the line.
        const TYPE = {
            end: /[^ \tA-Za-z_|&\[\]:?.]/,
            returnEnd: true,
            contains: [
                { scope: "keyword", match: /\bwhere\b/, endsParent: true },
                // In `extension E with U for T`, the traits of `for` follow the traits of `with`.
                { scope: "keyword", match: /\b(?:with|for)\b/ },
                { match: /[A-Za-z_][A-Za-z0-9_]*(?=\.[A-Za-z_])/ },
                { scope: "title.class", match: IDENT },
                { scope: "operator", match: /[|&]/ }
            ]
        };

        return {
            name: "XDLS",
            // A code block with no language is never highlighted as XDLS.
            disableAutodetect: true,
            contains: [
                // A fenced code block in doc comments is opaque: it holds no reference.
                {
                    scope: "comment",
                    begin: /\/\/\/[ \t]*(?:```|~~~)[^\n]*\n/,
                    end: /[^ \t\/]|\/(?!\/\/)/,
                    returnEnd: true,
                    contains: [
                        { match: FENCE, endsParent: true },
                        { match: /\/\/\/[^\n]*\n?/ }
                    ]
                },
                // The rest of a line of a doc comment. An inline code span is opaque, and an escaped
                // `[` or an image opens no reference.
                {
                    scope: "comment",
                    begin: /\/\/\//,
                    end: /$/,
                    contains: [
                        { match: /`+[^`\n]*`+/ },
                        { match: /\\./ },
                        { match: /!\[/ },
                        ...REFERENCES
                    ]
                },
                { scope: "comment", match: /\/\/[^\n]*/ },
                ...LITERALS,
                // Before keywords: schema keywords are contextual, so `for: String` declares a
                // property even though `for` is keyword-shaped. Its type follows.
                { match: [/[a-z_][A-Za-z0-9_]*/, /[ \t]*/, /:/], scope: { 1: "attr" }, starts: TYPE },
                // `closed` is a modifier only right before the keyword of a declaration; anywhere
                // else it is an ordinary name, as the specification says.
                { scope: "keyword", match: /\bclosed\b(?=\s+(?:root|record|trait|extension)\b)/ },
                // The name of a declaration is a type, whatever its case, as `record case`.
                {
                    match: [/\btype/, /[ \t]+/, IDENT, /[ \t]*/, /=/],
                    scope: { 1: "keyword", 3: "title.class", 5: "operator" },
                    starts: TYPE
                },
                {
                    match: [/\b(?:root|record|trait|extension|type)/, /[ \t]+/, IDENT],
                    scope: { 1: "keyword", 3: "title.class" }
                },
                // Traits follow `with` and `for`, and a branch of a union follows `|`.
                { scope: "keyword", match: /\b(?:with|for)\b/, starts: TYPE },
                { scope: "operator", match: /\|/, starts: TYPE },
                // The language server colors every segment of a package or an import name as a
                // namespace.
                {
                    scope: "keyword",
                    match: /\b(?:package|import)\b/,
                    starts: { end: /[^ \tA-Za-z0-9_.]/, returnEnd: true }
                },
                // The language server colors `matches` and `in` of a refinement as operators.
                { scope: "operator", match: /\b(?:matches|in)\b/ },
                { scope: "keyword", match: /\b(?:root|record|trait|extension|type|where|it|length|true|false)\b/ },
                // `default`, the type of a rule of defaults, is a type name, not a keyword.
                { scope: "title.class", match: /\bdefault\b/ },
                // A segment of a qualified type name before its last one is a namespace.
                { match: /[A-Za-z_][A-Za-z0-9_]*(?=\.[A-Za-z_])/ },
                { scope: "title.class", match: /\b[A-Z][A-Za-z0-9_]*\b/ },
                { scope: "attr", match: /[a-z_][A-Za-z0-9_]*/ },
                { scope: "operator", match: /\.\.|==|!=|<=|>=|[<>&|=]/ }
            ]
        };
    });
})();
