package de.tum.cit.aet.artemis.sandbox.util;

import java.util.Arrays;

/**
 * Finds the XML comments and CDATA sections of a Maven POM, which {@link BuildFileSyntax} reads around: Maven drops a comment and reads the text of
 * a CDATA section as text, so neither holds an element.
 */
final class MavenMarkup {

    static final String COMMENT_START = "<!--";

    static final String COMMENT_END = "-->";

    static final String CDATA_START = "<![CDATA[";

    static final String CDATA_END = "]]>";

    private MavenMarkup() {
    }

    /**
     * @return for each character of a Maven POM whether it belongs to an XML comment
     */
    static boolean[] commentsAndCdata(String content) {
        boolean[] masked = new boolean[content.length()];
        // The next opening of each kind, searched again only once it lies behind, so that the content is read once however many sections it holds.
        int comment = content.indexOf(COMMENT_START);
        int cdata = content.indexOf(CDATA_START);
        int index = 0;
        while (comment >= 0 || cdata >= 0) {
            // Whichever starts first: the delimiter of the other kind within a section is part of its text, e.g. the <![CDATA[ of a comment.
            boolean isComment = cdata < 0 || (comment >= 0 && comment < cdata);
            String opening = isComment ? COMMENT_START : CDATA_START;
            String closing = isComment ? COMMENT_END : CDATA_END;
            int start = isComment ? comment : cdata;
            int close = content.indexOf(closing, start + opening.length());
            index = close < 0 ? content.length() : close + closing.length();
            Arrays.fill(masked, start, index, true);
            comment = nextOpening(content, COMMENT_START, comment, index);
            cdata = nextOpening(content, CDATA_START, cdata, index);
        }
        return masked;
    }

    /**
     * The POM as Maven reads its elements: without comments, which Maven drops without a trace, e.g. within {@code -javaagent:<!-- -->ares-agent.jar}, and with the text of each
     * CDATA section in place of the section, written
     * as XML text, e.g. {@code <![CDATA[-Da=<b>]]>} as {@code -Da=&lt;b&gt;}, so that a value in CDATA reads like the same value without it and the
     * markup in it is no element.
     *
     * @param content the content of a Maven POM
     * @return the content to read the elements and their values from
     */
    static String withoutCommentsAndCdata(String content) {
        StringBuilder result = new StringBuilder(content.length());
        int comment = content.indexOf(COMMENT_START);
        int cdata = content.indexOf(CDATA_START);
        int index = 0;
        while (comment >= 0 || cdata >= 0) {
            boolean isComment = cdata < 0 || (comment >= 0 && comment < cdata);
            result.append(content, index, isComment ? comment : cdata);
            index = isComment ? skipComment(content, comment) : appendCdata(content, cdata, result);
            comment = nextOpening(content, COMMENT_START, comment, index);
            cdata = nextOpening(content, CDATA_START, cdata, index);
        }
        return result.append(content, index, content.length()).toString();
    }

    /** @return the offset after the comment that starts at the offset, which Maven drops; the end of the content if it is not closed */
    private static int skipComment(String content, int start) {
        int close = content.indexOf(COMMENT_END, start + COMMENT_START.length());
        return close < 0 ? content.length() : close + COMMENT_END.length();
    }

    /**
     * Appends the text of the CDATA section that starts at the offset as XML text.
     *
     * @return the offset after the section; the end of the content if it is not closed
     */
    private static int appendCdata(String content, int start, StringBuilder result) {
        int close = content.indexOf(CDATA_END, start + CDATA_START.length());
        String text = content.substring(start + CDATA_START.length(), close < 0 ? content.length() : close);
        result.append(text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"));
        return close < 0 ? content.length() : close + CDATA_END.length();
    }

    /**
     * @param opening the delimiter that opens a section, e.g. {@code <!--}
     * @param current the offset of the next opening found so far, or -1 if there is none
     * @param from    the offset after the last section read
     * @return the offset of the next opening at or after {@code from}, searched again only if the one found so far lies behind it, or -1 if there is none
     */
    private static int nextOpening(String content, String opening, int current, int from) {
        return current >= 0 && current < from ? content.indexOf(opening, from) : current;
    }
}
