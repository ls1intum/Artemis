package de.tum.cit.aet.artemis.core.service.markdown;

import java.io.StringReader;
import java.util.Set;
import java.util.regex.Pattern;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** Only the outlines and rules emitted by the pinned RaTeX SVG writer. No CSS, text, resources, links or events. */
final class MathSvgValidator {

    private static final String SVG = "http://www.w3.org/2000/svg";

    private static final Set<String> SHAPES = Set.of("path", "line", "rect");

    private static final Pattern PATH = Pattern.compile("[MmLlHhVvCcSsQqTtAaZz0-9., +\\-]++");

    private static final Pattern NUMBER = Pattern.compile("-?\\d{1,6}(?:\\.\\d{1,12})?");

    private static final Pattern COLOR = Pattern.compile("none|rgba\\(\\d{1,3},\\d{1,3},\\d{1,3},(?:0(?:\\.\\d{1,12})?|1(?:\\.0{1,12})?)\\)");

    private MathSvgValidator() {
    }

    static boolean valid(String svg) {
        if (!svg.startsWith("<svg ") || svg.length() > 512 * 1024 || svg.contains("&") || svg.contains("<!") || svg.contains("<?") || !svg.chars().allMatch(c -> c < 128)) {
            return false;
        }
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try {
            var reader = factory.createXMLStreamReader(new StringReader(svg));
            int depth = 0;
            int shapes = 0;
            while (reader.hasNext()) {
                switch (reader.next()) {
                    case XMLStreamConstants.START_ELEMENT -> {
                        if (!SVG.equals(reader.getNamespaceURI()) || !reader.getPrefix().isEmpty() || !attributesAllowed(reader)) {
                            return false;
                        }
                        if (++depth == 1) {
                            if (!"svg".equals(reader.getLocalName()) || reader.getNamespaceCount() != 1) {
                                return false;
                            }
                        }
                        else if (depth != 2 || !SHAPES.contains(reader.getLocalName()) || reader.getNamespaceCount() != 0 || ++shapes > 4096) {
                            return false;
                        }
                    }
                    case XMLStreamConstants.END_ELEMENT -> depth--;
                    case XMLStreamConstants.END_DOCUMENT, XMLStreamConstants.SPACE -> {
                    }
                    default -> {
                        if (!reader.isWhiteSpace()) {
                            return false;
                        }
                    }
                }
            }
            return shapes > 0;
        }
        catch (XMLStreamException invalid) {
            return false;
        }
    }

    private static boolean attributesAllowed(XMLStreamReader reader) {
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            String value = reader.getAttributeValue(i);
            boolean valid = switch (reader.getAttributeLocalName(i)) {
                case "d" -> PATH.matcher(value).matches();
                case "fill", "stroke" -> COLOR.matcher(value).matches();
                case "fill-rule" -> "nonzero".equals(value);
                case "stroke-linecap", "stroke-linejoin" -> "round".equals(value);
                case "viewBox", "stroke-dasharray" -> value.length() < 100 && java.util.Arrays.stream(value.split(" ")).allMatch(number -> NUMBER.matcher(number).matches());
                case "width", "height" -> NUMBER.matcher(value.endsWith("pt") ? value.substring(0, value.length() - 2) : value).matches();
                case "x", "y", "x1", "x2", "y1", "y2", "stroke-width" -> NUMBER.matcher(value).matches();
                default -> false;
            };
            if (!valid || reader.getAttributeNamespace(i) != null) {
                return false;
            }
        }
        return true;
    }
}
