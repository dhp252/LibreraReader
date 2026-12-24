package android.view;
import android.content.Context;
/** Compiles the app's notes and dialogs; none is ever shown here. */
public class View {
    public static final int VISIBLE = 0, GONE = 8;
    public interface OnClickListener { void onClick(View v); }
    public View() { }
    public View(Context c) { }
    public Context getContext() { return null; }
    public <T extends View> T findViewById(int id) { return null; }
    public View findViewWithTag(Object t) { return null; }
    public void setTag(Object t) { }
    public void setId(int i) { }
    public void setPadding(int a, int b, int c, int d) { }
    public void setVisibility(int v) { }
    public void setBackground(android.graphics.drawable.Drawable d) { }
    public void setBackgroundDrawable(android.graphics.drawable.Drawable d) { }
    public void setOnClickListener(OnClickListener l) { }
    public boolean postDelayed(Runnable r, long ms) { return true; }
    public boolean removeCallbacks(Runnable r) { return true; }
    public ViewPropertyAnimator animate() { return null; }
    public boolean onTouchEvent(MotionEvent e) { return false; }
    public boolean dispatchTouchEvent(MotionEvent e) { return false; }
    public ViewParent getParent() { return null; }
    public ViewGroup.LayoutParams getLayoutParams() { return null; }
    public void setLayoutParams(ViewGroup.LayoutParams p) { }
    public void setMinimumWidth(int w) { }
    public void setMinimumHeight(int h) { }
}
