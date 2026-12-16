package cn.readpad.touchdemo.game;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.util.Log;

import cn.readpad.touchdemo.R;

/**
 * 打地鼠音效：背景音乐循环 + 命中/失误/开始/结束提示音。
 * 使用 SoundPool 异步播放，开销小、延迟低，不阻塞对局逻辑。
 */
public class GameAudio {
    private static final String TAG = "TouchDemo";

    private SoundPool pool;
    private int bgmId;
    private int hitId;
    private int missId;
    private int startId;
    private int overId;
    private int bgmStream;
    private boolean loaded;
    private boolean bgmWanted;
    private boolean released;

    public GameAudio(Context context) {
        SoundPool.Builder builder = new SoundPool.Builder();
        builder.setMaxStreams(8);
        builder.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build());
        pool = builder.build();
        pool.setOnLoadCompleteListener(new SoundPool.OnLoadCompleteListener() {
            @Override
            public void onLoadComplete(SoundPool soundPool, int sampleId, int status) {
                if (status != 0) {
                    Log.w(TAG, "sound load failed id=" + sampleId + " status=" + status);
                }
                if (!released && sampleId == bgmId) {
                    loaded = true;
                    if (bgmWanted) {
                        startBgmNow();
                    }
                }
            }
        });
        bgmId = pool.load(context, R.raw.game_bgm, 1);
        hitId = pool.load(context, R.raw.game_hit, 1);
        missId = pool.load(context, R.raw.game_miss, 1);
        startId = pool.load(context, R.raw.game_start, 1);
        overId = pool.load(context, R.raw.game_over, 1);
    }

    /** 开始循环播放背景音乐；加载完成前的调用会在加载完成后自动起播。 */
    public void startBgm() {
        if (released) {
            return;
        }
        bgmWanted = true;
        if (loaded) {
            startBgmNow();
        }
    }

    private void startBgmNow() {
        if (released || pool == null || bgmStream != 0) {
            return;
        }
        bgmStream = pool.play(bgmId, 0.45f, 0.45f, 0, -1, 1f);
    }

    public void stopBgm() {
        bgmWanted = false;
        if (pool != null && bgmStream != 0) {
            pool.stop(bgmStream);
            bgmStream = 0;
        }
    }

    public void playHit() {
        play(hitId, 1.0f);
    }

    public void playMiss() {
        play(missId, 0.8f);
    }

    public void playStart() {
        play(startId, 0.9f);
    }

    public void playOver() {
        play(overId, 0.95f);
    }

    private void play(int id, float volume) {
        if (released || pool == null) {
            return;
        }
        pool.play(id, volume, volume, 1, 0, 1f);
    }

    /** 应用退到后台时暂停：停背景音乐并释放底层流。 */
    public void pause() {
        stopBgm();
        if (pool != null) {
            pool.autoPause();
        }
    }

    /** 回到前台恢复播放（背景音乐由业务重新 startBgm）。 */
    public void resume() {
        if (pool != null) {
            pool.autoResume();
        }
    }

    public void release() {
        released = true;
        bgmWanted = false;
        bgmStream = 0;
        if (pool != null) {
            pool.release();
            pool = null;
        }
    }
}
