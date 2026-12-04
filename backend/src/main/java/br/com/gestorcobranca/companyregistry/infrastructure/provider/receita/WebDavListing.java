package br.com.gestorcobranca.companyregistry.infrastructure.provider.receita;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Leitura da resposta {@code PROPFIND} (WebDAV, 207 Multi-Status) da Receita, com parser endurecido
 * (SEG-20261204-45): DOCTYPE recusado, sem entidades externas nem XInclude, processamento seguro, com namespaces.
 * Devolve só as entradas imediatamente abaixo do caminho pedido.
 */
final class WebDavListing {

    private static final String DAV = "DAV:";
    private static final Pattern ETAG = Pattern.compile("^[A-Za-z0-9\"\\-:/]{1,128}$");

    private WebDavListing() {
    }

    /** Entrada da pasta: nome (último segmento), se é pasta, tamanho e ETag (saneado; nulo se fora do formato). */
    record Entry(String name, boolean collection, long size, String etag) {
    }

    /**
     * @param body      resposta já limitada em tamanho
     * @param basePath  caminho pedido, com a barra final (ex.: {@code /public.php/dav/files/<token>/Dados/Cadastros/CNPJ/})
     */
    static List<Entry> parse(byte[] body, String basePath) {
        org.w3c.dom.Document document;
        try {
            document = builder().parse(new InputSource(new ByteArrayInputStream(body)));
        } catch (Exception e) {
            throw new IllegalArgumentException("resposta WebDAV inválida");
        }
        List<Entry> entries = new ArrayList<>();
        NodeList responses = document.getElementsByTagNameNS(DAV, "response");
        for (int i = 0; i < responses.getLength(); i++) {
            Element response = (Element) responses.item(i);
            String href = text(response, "href");
            if (href == null) {
                continue;
            }
            String path;
            try {
                path = URLDecoder.decode(href.strip(), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (path.startsWith("http://") || path.startsWith("https://")) {
                continue; // só caminhos relativos ao host consultado
            }
            if (!path.startsWith(basePath) || path.length() == basePath.length()) {
                continue; // a própria pasta ou outro caminho
            }
            String rest = path.substring(basePath.length());
            boolean collection = response.getElementsByTagNameNS(DAV, "collection").getLength() > 0;
            if (rest.endsWith("/")) {
                rest = rest.substring(0, rest.length() - 1);
            }
            if (rest.isEmpty() || rest.contains("/") || rest.contains("\\") || rest.equals("..") || rest.equals(".")) {
                continue;
            }
            long size = -1;
            String length = text(response, "getcontentlength");
            if (length != null) {
                try {
                    size = Long.parseLong(length.strip());
                } catch (NumberFormatException ignored) {
                    size = -1;
                }
            }
            String etag = text(response, "getetag");
            etag = etag == null || !ETAG.matcher(etag.strip()).matches() ? null : etag.strip();
            entries.add(new Entry(rest, collection, size, etag));
        }
        return entries;
    }

    private static String text(Element parent, String localName) {
        NodeList nodes = parent.getElementsByTagNameNS(DAV, localName);
        if (nodes.getLength() == 0) {
            return null;
        }
        Node node = nodes.item(0);
        return node.getTextContent();
    }

    static DocumentBuilder builder() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        builder.setErrorHandler(null);
        return builder;
    }
}
