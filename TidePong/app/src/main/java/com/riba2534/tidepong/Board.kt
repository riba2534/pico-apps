package com.riba2534.tidepong

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

private val deep = Color(0xF0112838)
private val mint = Color(0xFFA3EFDB)
private val honey = Color(0xFFFFCC82)

@Composable
private fun Session.ActionButton(label: String, action: ()->Unit) {
    Button(onClick = { press(action) },size=ButtonDefaults.Regular) { Text(label) }
}

@Composable
private fun Line(content: @Composable RowScope.()->Unit) {
    Row(horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically,content=content)
}

@Composable
private fun Hint(text: String) {
    Text(text,style=PicoTheme.typography.titleMedium,color=mint)
}

@Composable
private fun Session.Effects() {
    Line {
        ActionButton(if (mute) "开启声音与震动" else "静音并关闭震动",::audio)
        ActionButton(if (shadows) "落点影 开" else "落点影 关",::shade)
        ActionButton(if (trails) "球迹 开" else "球迹 关",::tail)
    }
}

@Composable
fun Board(session: Session) = with(session) {
    Column(
        Modifier.fillMaxSize().background(deep,RoundedCornerShape(38.dp)).padding(36.dp),
        horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.SpaceEvenly,
    ) {
        Text(when {
            complete -> "本局结束"
            paused -> "已暂停"
            else -> "潮汐乒乓"
        },style=PicoTheme.typography.headlineLarge,color=Color.White)
        if (progress<100) {
            Hint("球馆准备中    $progress %")
            return@Column
        }
        when {
            complete -> {
                Text(summary,style=PicoTheme.typography.headlineSmall,color=honey)
                Hint("${control.label}    ${mode.label}    本档最佳 ${best()}")
                Line { ActionButton("再赛   A / X",::next); ActionButton("换玩法",::menu) }
            }
            paused -> {
                Hint(headline)
                Hint(status)
                Effects()
                Line {
                    ActionButton("继续   B / Y",::resume)
                    ActionButton("校准拍面",::calibrate)
                    ActionButton("重开",::begin)
                    ActionButton("回球馆",::menu)
                }
                Hint("按摇杆居中，握把键校准拍面")
            }
            page<3 -> {
                val title = when (page) {
                    0 -> "1 / 3    留在原位"
                    1 -> "2 / 3    先抛再打"
                    else -> "3 / 3    落台再接"
                }
                Text(title,style=PicoTheme.typography.headlineSmall,color=honey)
                when (page) {
                    0 -> {
                        Hint("面朝空处，系好腕带。只在身前小幅挥拍，放过远球。")
                        Hint("选好持拍手，舒适握住手柄，点校准或在准备页按摇杆居中。")
                        Line {
                            ActionButton(if (left) "左手持拍" else "右手持拍",::flip)
                            ActionButton("校准拍面",::calibrate)
                            ActionButton(control.label,::setControl)
                        }
                        Hint(status)
                    }
                    1 -> {
                        Hint("按 A / X 自动向上抛球，或按另一手的扳机从手边抛球。")
                        Hint("在端线外等球回落，拍面略向下轻推。用拍面击球，拍柄不计。")
                        Hint("发球先落自己这边，再过网落对面。发球擦网过台重发。")
                    }
                    else -> {
                        Hint("来球在我方反弹一次后，拍面微仰轻推。摩擦上提或下切。")
                        Hint("B / Y 暂停。坐姿辅助缩小接球范围，原地就能打。")
                        Hint("没有手柄时选面板辅助。每拍点一次方向，成绩分开记录。")
                    }
                }
                Line { ActionButton("下一步   A / X",::next); ActionButton("跳过") { page=3 } }
            }
            else -> {
                Text("${mode.label}    ${control.label}    本档最佳 ${best()}",style=PicoTheme.typography.titleLarge,color=honey)
                Line {
                    ActionButton("玩法 · ${mode.label}") { mode=mode.next() }
                    ActionButton("对手 · ${level.label}") { level=level.next() }
                    ActionButton(control.label,::setControl)
                }
                Line {
                    ActionButton(if (left) "左手持拍" else "右手持拍",::flip)
                    ActionButton("校准拍面",::calibrate)
                    ActionButton("重新居中",::recenter)
                }
                Effects()
                Hint(status)
                Line {
                    ActionButton("上手教学") { page=0 }
                    ActionButton("开局   A / X",::begin)
                }
            }
        }
    }
}

@Composable
private fun StripText(value: String, limit: Int, color: Color = Color.White) {
    val scale = remember(limit) { TextAutoSize.StepBased(8.sp,limit.sp,1.sp) }
    Box(contentAlignment=Alignment.Center) {
        Text(value,color=color,style=PicoTheme.typography.titleLarge.copy(
            fontWeight=if (limit==40) FontWeight.ExtraBold else FontWeight.Bold,
            fontFeatureSettings="tnum",lineHeight=if (limit==40) 1.04.em else 1.2.em
        ),autoSize=scale,maxLines=1)
    }
}

@Composable
private fun Session.StripTitle() {
    val score = stripScore
    if (score==null) {
        StripText(headline,22)
        return
    }
    Layout(measurePolicy=StripLayout.score,content={
        StripText(control.label,22,mint)
        StripText("你",22)
        StripText(score.player.toString(),40)
        StripText(":",30,honey)
        StripText(score.cpu.toString(),40)
        StripText("对手",22)
        StripText(score.rule,22,mint)
    })
}

@Composable
fun Strip(session: Session) = with(session) {
    val layout = StripLayout.forControl(control)
    Layout(modifier=Modifier.fillMaxSize().background(deep,RoundedCornerShape(24.dp)),
        measurePolicy=layout,content={
            StripTitle()
            StripText(tip,20,honey)
            for (key in layout.keys) {
                Button(onClick={ press { key.activate(game) { pause() } } },
                    size=ButtonDefaults.Regular,contentPadding=PaddingValues(horizontal=8.dp)) {
                    StripText(key.label,22)
                }
            }
        })
}
