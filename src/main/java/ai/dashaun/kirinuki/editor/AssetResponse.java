package ai.dashaun.kirinuki.editor;

public record AssetResponse(String name, String url, String kind, String fontFamily) {

    public AssetResponse(String name, String url, String kind) {
        this(name, url, kind, null);
    }
}
