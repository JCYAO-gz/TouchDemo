package cn.readpad.touchdemo;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.widget.TextView;

/**
 * 模块占位页：各模块（画板/游戏/视频控制/PPT控制）尚未实现时的统一占位。
 * 后续每个模块会用独立 Activity 替换本页的入口跳转。
 */
public class ModulePlaceholderActivity extends Activity {

    public static final String EXTRA_TITLE = "title";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_placeholder);

        TextView title = findViewById(R.id.placeholder_title);
        String name = getIntent().getStringExtra(EXTRA_TITLE);
        if (name == null) {
            name = getString(R.string.app_name);
        }
        title.setText(name);
        setTitle(name);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER) {
            finish();
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }
}
