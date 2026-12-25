package com.bw.ardenner.template;

import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.PdfaValidator;
import com.bw.ardenner.ValidationResult;
import com.bw.ardenner.template.model.Crop;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.LayoutImage;
import com.bw.ardenner.template.model.Rect;
import com.bw.ardenner.template.model.Region;
import com.sun.net.httpserver.HttpServer;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The import of SVG pictures: the PDF shows what jSVG draws, nothing becomes pixels, the invoice stays valid, and a
 * file can't do any harm.
 */
class SvgPictureTest {

    @TempDir
    Path tmp;

    /**
     * An invisible frame would not count, so there is a thin light gray one: the pictures are 100 x 100.
     */
    private static final String FRAME = "<path d='M0 0H100V100H0ZM1 1V99H99V1Z' fill='#eeeeee'/>";

    private static final String EVERYTHING = "<linearGradient id='g'><stop stop-color='red'/><stop offset='1' "
            + "stop-color='blue' stop-opacity='0.2'/></linearGradient><radialGradient id='r'><stop stop-color='lime'/>"
            + "<stop offset='0.5' stop-color='#123'/><stop offset='1' stop-color='yellow'/></radialGradient>"
            + "<clipPath id='c'><circle cx='50' cy='50' r='40'/></clipPath>"
            + "<rect x='5' y='5' width='40' height='40' fill='url(#g)' opacity='0.7'/>"
            + "<g opacity='0.5' clip-path='url(#c)'><rect x='30' y='30' width='60' height='60' fill='url(#r)'/>"
            + "<path d='M10 90Q50 10 90 90' fill='none' stroke='url(#g)' stroke-width='6' stroke-dasharray='9 3'/></g>"
            + "<rect x='60' y='5' width='30' height='20' fill='black' fill-opacity='0.4' stroke='red'/>";

    private static byte[] svg(String content) {
        return bytes("<svg xmlns='http://www.w3.org/2000/svg' xmlns:xlink='http://www.w3.org/1999/xlink' "
                + "viewBox='0 0 100 100'>" + content + "</svg>");
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * The PDF of an SVG, as the import makes it.
     */
    private static LayoutImage pdf(byte[] svg) throws IOException {
        SvgImport read = SvgImport.read(svg);
        return read.convert(read.content()).image();
    }

    /**
     * How many values (red, green, blue) of every third pixel differ by more than a little.
     */
    private static int differences(BufferedImage a, BufferedImage b) {
        Assertions.assertEquals(a.getWidth(), b.getWidth());
        Assertions.assertEquals(a.getHeight(), b.getHeight());
        int n = 0;
        for (int y = 0; y < a.getHeight(); y += 3)
            for (int x = 0; x < a.getWidth(); x += 3)
                for (int shift = 0; shift < 24; shift += 8)
                    if (Math.abs((a.getRGB(x, y) >> shift & 0xff) - (b.getRGB(x, y) >> shift & 0xff)) > 24)
                        ++n;
        return n;
    }

    /**
     * The PDF looks as jSVG draws: shapes, lines, gradients, opacity, clip paths, text. Only edges may differ a little.
     */
    @Test
    void test_pdfLikeJsvg() throws Exception {
        List<String> contents = List.of(
                "<path d='M20 20 L60 20 60 60 20 60Z' fill='red'/><circle cx='70' cy='70' r='20' fill='#0a0'/>",
                "<path d='M20 60C20 20 60 20 60 60Z' fill='red'/><path d='M20 90Q40 50 60 90Z' fill='blue'/>",
                "<polyline points='20,20 60,20 60 60' fill='none' stroke='red' stroke-width='4' "
                        + "stroke-linejoin='round'/><line x1='20' y1='80' x2='80' y2='80' stroke='blue' "
                        + "stroke-width='4' stroke-dasharray='10, 5' stroke-linecap='round'/>",
                "<path fill-rule='evenodd' fill='red' d='M20 20H80V80H20ZM40 40H60V60H40Z'/>",
                "<g transform='translate(50 50) rotate(30)'><rect width='30' height='10' fill='red' "
                        + "transform='scale(1 -1) skewX(20)'/></g>",
                "<linearGradient id='g'><stop offset='0' stop-color='red'/><stop offset='1' stop-color='blue'/>"
                        + "</linearGradient><rect x='10' y='10' width='80' height='80' fill='url(#g)'/>",
                "<radialGradient id='g' fx='0.3'><stop offset='0' stop-color='red'/><stop offset='0.5' "
                        + "stop-color='#ff0'/><stop offset='1' stop-color='blue'/></radialGradient>"
                        + "<rect x='10' y='10' width='80' height='80' fill='url(#g)'/>",
                "<linearGradient id='g' x2='0' y2='1'><stop offset='0' stop-color='red'/><stop offset='1' "
                        + "stop-color='red' stop-opacity='0'/></linearGradient>"
                        + "<rect x='10' y='10' width='80' height='80' fill='url(#g)'/>",
                "<g opacity='0.5'><rect x='10' y='10' width='50' height='50' fill='red'/>"
                        + "<rect x='40' y='40' width='50' height='50' fill='blue' fill-opacity='0.5'/></g>",
                "<clipPath id='c'><circle cx='50' cy='50' r='30'/></clipPath><g clip-path='url(#c)'>"
                        + "<rect x='10' y='10' width='80' height='80' fill='red'/></g>",
                "<style>.a{fill:green}</style><rect class='a' x='10' y='10' width='30' height='30'/>"
                        + "<defs><rect id='u' width='20' height='20' fill='blue'/></defs><use href='#u' x='60' y='60'/>",
                "<text x='10' y='50' font-family='sans-serif' font-size='20' fill='navy'>Logo</text>",
                EVERYTHING);
        for (String content : contents) {
            SvgImport svg = SvgImport.read(svg(FRAME + content));
            SvgImport.Converted converted = svg.convert(svg.content());
            BufferedImage drawing = svg.drawing(), pdf = converted.preview();
            Assertions.assertEquals(SvgImport.PREVIEW_SIZE, Math.max(drawing.getWidth(), drawing.getHeight()));
            int different = differences(drawing, pdf);
            // 640,000 pixels are compared, three values each.
            Assertions.assertTrue(different < 6_000, different + ": " + content);
        }
    }

    /**
     * Nothing is ever loaded: neither from the network nor from a file, whatever refers to it.
     */
    @Test
    void test_nothingIsLoaded() throws Exception {
        Path secret = tmp.resolve("secret.txt");
        Files.writeString(secret, "M0 0H50V50Z");
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            byte[] answer = bytes("M0 0H50V50Z");
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
        try {
            String web = "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + "/";
            // The server works.
            new java.net.URL(web).openStream().close();
            Assertions.assertEquals(1, requests.getAndSet(0));

            String rect = "<rect width='50' height='50'/>";
            String head = "<svg xmlns='http://www.w3.org/2000/svg' xmlns:xlink='http://www.w3.org/1999/xlink'";
            for (String url : List.of(web + "a", secret.toUri().toString())) {
                List<String> contents = List.of(
                        "<!DOCTYPE svg SYSTEM '" + url + "'>" + head + ">" + rect + "</svg>",
                        "<!DOCTYPE svg PUBLIC '-//W3C//DTD SVG 1.1//EN' '" + url + "'>" + head + ">" + rect + "</svg>",
                        "<!DOCTYPE svg [<!ENTITY % p SYSTEM '" + url + "'>%p;]>" + head + ">" + rect + "</svg>",
                        "<!DOCTYPE svg [<!ENTITY x SYSTEM '" + url + "'>]>" + head + "><text y='20'>&x;</text>"
                                + rect + "</svg>",
                        "<?xml-stylesheet href='" + url + "' type='text/css'?>" + head + ">" + rect + "</svg>",
                        head + " xsi:schemaLocation='http://www.w3.org/2000/svg " + url
                                + "' xmlns:xsi='http://www.w3.org/2001/XMLSchema-instance'>" + rect + "</svg>",
                        head + "><xi:include xmlns:xi='http://www.w3.org/2001/XInclude' href='" + url + "'/>" + rect
                                + "</svg>",
                        head + " xml:base='" + url + "'><a xlink:href='" + url + "'>" + rect + "</a></svg>",
                        head + "><image width='9' height='9' xlink:href='" + url + "'/>" + rect + "</svg>",
                        head + "><use xlink:href='" + url + "#a'/>" + rect + "</svg>",
                        head + "><style>@import url(" + url + ");rect{fill:url(" + url + "#a)}</style>" + rect
                                + "</svg>",
                        head + "><style>@font-face{font-family:x;src:url(" + url + ")}</style>"
                                + "<text font-family='x'>a</text>" + rect + "</svg>",
                        head + "><rect width='9' height='9' clip-path='url(" + url + "#a)'/>" + rect + "</svg>",
                        head + "><script href='" + url + "'/>" + rect + "</svg>",
                        head + "><foreignObject><iframe xmlns='http://www.w3.org/1999/xhtml' src='" + url
                                + "'/></foreignObject>" + rect + "</svg>");
                for (String content : contents) {
                    try {
                        SvgImport read = SvgImport.read(bytes(content));
                        read.convert(read.content());
                    } catch (IOException e) {
                        // Refusing it is fine, too.
                    }
                }
            }
            Assertions.assertEquals(0, requests.get());
        } finally {
            server.stop(0);
        }
    }

    private static Layout layout(byte[] svg, Rect rect, Double width) throws Exception {
        Layout l = new Layout();
        l.putImage("logo", pdf(svg));
        Element e = new Element();
        e.type = Element.Type.IMAGE;
        e.image = "logo";
        e.rect = rect;
        e.width = width;
        (rect != null ? l.fields : l.parts).add(e);
        return l;
    }

    private static TemplateEngine.Result render(Layout l, PdfStandardProfile level) throws Exception {
        TemplateEngine.Result r = TemplateEngine.render(TestTemplates.letterhead(true), l, new DocumentContent(),
                Locale.GERMAN, level, List.of());
        Assertions.assertEquals(List.of(), r.problems());
        return r;
    }

    private static int images(PDDocument doc) {
        int n = 0;
        for (COSObject o : doc.getDocument().getObjectsByType(COSName.XOBJECT))
            if (o.getObject() instanceof COSStream s && COSName.IMAGE.equals(s.getCOSName(COSName.SUBTYPE)))
                ++n;
        return n;
    }

    /**
     * The ICC profiles of RGB in a document: streams with three components and the signature of a profile.
     */
    private static int profiles(PDDocument doc) throws IOException {
        int n = 0;
        for (COSObjectKey key : doc.getDocument().getXrefTable().keySet())
            if (doc.getDocument().getObjectFromPool(key).getObject() instanceof COSStream s
                    && s.getInt(COSName.N) == 3) {
                byte[] head;
                try (java.io.InputStream in = s.createInputStream()) {
                    head = in.readNBytes(40);
                }
                if (head.length == 40 && new String(head, 36, 4, StandardCharsets.ISO_8859_1).equals("acsp"))
                    ++n;
            }
        return n;
    }

    /**
     * In a fixed place and in the body, cropped, turned and transparent: valid in every level, without any pixels, and
     * one profile of sRGB for all colours.
     */
    @Test
    void test_invoice() throws Exception {
        byte[] svg = svg(FRAME + EVERYTHING);
        for (boolean fixed : new boolean[]{true, false}) {
            Layout l = layout(svg, fixed ? new Rect(30, 120, 40, 30) : null, fixed ? null : 35.0);
            byte[] stored = l.images.get("logo").data();
            if (!fixed)
                l.regions.add(new Region(false, new Rect(25, 100, 165, 150)));
            Element e = (fixed ? l.fields : l.parts).get(0);
            for (boolean changed : new boolean[]{false, true}) {
                if (changed) {
                    e.crop = new Crop(10, 20, 5, 5);
                    e.rotation = 30;
                    e.opacity = 50;
                    // It has no resolution.
                    e.dpi = 72;
                }
                l = Layout.fromJson(l.toJson());
                e = (fixed ? l.fields : l.parts).get(0);
                Assertions.assertEquals(LayoutImage.PDF, l.images.get("logo").format());
                Assertions.assertArrayEquals(stored, l.images.get("logo").data());
                for (PdfStandardProfile level : TemplatePreparer.LEVELS) {
                    String what = level + ", fixed " + fixed + ", changed " + changed;
                    TemplateEngine.Result r = render(l, level);
                    ValidationResult v = PdfaValidator.validate(r.pdf());
                    Assertions.assertTrue(v.isConform(), what + ": " + v);
                    PictureSize size = r.pictures().get(0);
                    Assertions.assertEquals(changed ? 8500 : 10_000, size.width(), what);
                    Assertions.assertEquals(changed ? 7500 : 10_000, size.height(), what);
                    Assertions.assertEquals(stored.length, size.bytes(), what);
                    try (PDDocument doc = Loader.loadPDF(r.pdf());
                         PDDocument empty = Loader.loadPDF(render(new Layout(), level).pdf())) {
                        Assertions.assertEquals(images(empty), images(doc), what);
                        Assertions.assertEquals(profiles(empty) + 1, profiles(doc), what);
                    }
                }
            }
        }
    }
}
