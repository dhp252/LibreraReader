package android.app;
public class Activity extends android.content.Context {
    public Activity(java.io.File home) { super(home); }
    public Activity() { }
    public boolean isFinishing() { return false; }
    /** No screen: notes and holds find no place to show and are skipped, the logic around them runs. */
    @SuppressWarnings("TypeParameterUnusedInFormals")
    public <T extends android.view.View> T findViewById(int id) { return null; }
    public android.content.Intent getIntent() { return new android.content.Intent(); }
}
