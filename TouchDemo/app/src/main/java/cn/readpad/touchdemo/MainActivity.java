package cn.readpad.touchdemo;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

/**
 * 主页：2×2 模块入口（画板 / 游戏 / 视频控制 / PPT 控制）。
 * 遥控器方向键按焦点移动，OK 进入；也支持触摸/鼠标点击卡片进入。
 */
public class MainActivity extends Activity implements View.OnClickListener {

    private View[][] grid;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        View cardBoard = findViewById(R.id.card_board);
        View cardGame = findViewById(R.id.card_game);
        View cardVideo = findViewById(R.id.card_video);
        View cardPpt = findViewById(R.id.card_ppt);

        // grid[row][col]
        grid = new View[][]{
                {cardBoard, cardGame},
                {cardVideo, cardPpt}
        };

        cardBoard.setOnClickListener(this);
        cardGame.setOnClickListener(this);
        cardVideo.setOnClickListener(this);
        cardPpt.setOnClickListener(this);

        cardBoard.setTag(getString(R.string.module_board));
        cardGame.setTag(getString(R.string.module_game));
        cardVideo.setTag(getString(R.string.module_video));
        cardPpt.setTag(getString(R.string.module_ppt));

        cardBoard.requestFocus();
    }

    @Override
    public void onClick(View v) {
        Object tag = v.getTag();
        if (tag instanceof String) {
            openModule(v, (String) tag);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        int row = -1;
        int col = -1;
        for (int r = 0; r < 2; r++) {
            for (int c = 0; c < 2; c++) {
                if (grid[r][c].hasFocus()) {
                    row = r;
                    col = c;
                }
            }
        }
        if (row >= 0) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    grid[row][1 - col].requestFocus();
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    grid[row][1 - col].requestFocus();
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    grid[1 - row][col].requestFocus();
                    return true;
                default:
                    break;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    private void openModule(View card, String title) {
        if (card.getId() == R.id.card_board) {
            startActivity(new Intent(this, cn.readpad.touchdemo.board.BoardActivity.class));
        } else if (card.getId() == R.id.card_game) {
            startActivity(new Intent(this, cn.readpad.touchdemo.game.GameActivity.class));
        } else if (card.getId() == R.id.card_video) {
            startActivity(new Intent(this, cn.readpad.touchdemo.video.VideoActivity.class));
        } else if (card.getId() == R.id.card_ppt) {
            startActivity(new Intent(this, cn.readpad.touchdemo.ppt.PptActivity.class));
        }
    }
}
