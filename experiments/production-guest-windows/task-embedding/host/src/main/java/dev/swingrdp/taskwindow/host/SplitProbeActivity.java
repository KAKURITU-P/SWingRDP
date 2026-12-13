// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.taskwindow.host;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import androidx.window.embedding.EmbeddingAspectRatio;
import androidx.window.embedding.RuleController;
import androidx.window.embedding.SplitAttributes;
import androidx.window.embedding.SplitController;
import androidx.window.embedding.SplitPairFilter;
import androidx.window.embedding.SplitPairRule;
import java.util.Set;

public final class SplitProbeActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var target = new ComponentName("dev.swingrdp.taskwindow.guest", "dev.swingrdp.compatfixture.FixtureActivity");
        var status = SplitController.getInstance(this).getSplitSupportStatus();
        Log.i("SwingTaskEmbedding", "device split support: " + status);
        var start = new Button(this);
        start.setText("Open trusted guest pane");
        start.setOnClickListener(button -> {
            var attributes = new SplitAttributes.Builder().setSplitType(SplitAttributes.SplitType.ratio(31f / 58f))
                .setLayoutDirection(SplitAttributes.LayoutDirection.TOP_TO_BOTTOM).build();
            var rule = new SplitPairRule.Builder(Set.of(new SplitPairFilter(getComponentName(), target, null)))
                .setMinWidthDp(0).setMinHeightDp(0).setMinSmallestWidthDp(0)
                .setMaxAspectRatioInPortrait(EmbeddingAspectRatio.ALWAYS_ALLOW)
                .setDefaultSplitAttributes(attributes).build();
            RuleController.getInstance(this).setRules(Set.of(rule));
            startActivity(new Intent().setComponent(target));
        });
        setContentView(start);
    }
}
