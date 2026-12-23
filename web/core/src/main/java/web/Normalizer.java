package web;
import org.teavm.jso.JSBody;
public class Normalizer {
    public enum Form { NFC, NFD, NFKC, NFKD }
    @JSBody(params = {"s", "f"}, script = "return s.normalize(f);")
    private static native String n(String s, String f);
    public static String normalize(String s, Form f) { return n(s, f.name()); }
}
