package com.whale.ime.compose.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whale.ime.compose.keyboard.ImeCardShape
import com.whale.ime.compose.keyboard.LocalImePalette

private val keys = listOf("C ⌫ ( ) %", "7 8 9 ÷", "4 5 6 ×", "1 2 3 −", "0 . = +")
    .map { it.split(' ') }

@Composable
internal fun CalculatorPanel(state: MutableState<Calculator>, onCopy: (String) -> Unit, onInsert: (String) -> Boolean) {
    var calculator by state
    var status by remember { mutableStateOf<String?>(null) }
    var showScience by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }

    fun press(key: String) {
        status = null
        calculator = when (key) {
            "C" -> calculator.clear()
            "⌫" -> calculator.delete()
            "=" -> calculator.evaluate()
            else -> calculator.enter(key)
        }
    }

    val readout: @Composable (Modifier) -> Unit = { modifier ->
        CalculatorReadout(calculator, status, modifier, onCopy = { result ->
            onCopy(result)
            status = "已复制"
        }, onInsert = { result ->
            if (!onInsert(result)) status = "当前输入框无法插入"
        })
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            ToolButton(if (showScience) "基础" else "科学", onClick = { showScience = !showScience; showHistory = false })
            if (showScience) ToolButton(if (calculator.degrees) "DEG" else "RAD", onClick = {
                calculator = calculator.copy(degrees = !calculator.degrees)
            })
            ToolButton(if (showHistory) "返回计算" else "历史", onClick = { showHistory = !showHistory })
        }
        if (showHistory) {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (calculator.history.isEmpty()) Text("暂无计算记录", color = LocalImePalette.current.onSurface)
                calculator.history.asReversed().forEach { (expression, result) ->
                    ToolButton("$expression = $result", Modifier.fillMaxWidth()) {
                        calculator = calculator.clear().copy(expression = result)
                        showHistory = false
                    }
                }
            }
            return@Column
        }
        if (showScience) {
            val functions = listOf("sin(", "cos(", "tan(", "asin(", "acos(", "atan(", "sqrt(", "cbrt(",
                "root(", "ln(", "log(", "logb(", "exp(", "abs(", "^", "!", " mod ", "E", "π", "e", "Ans", ",")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                functions.forEach { token -> ToolButton(token.trim(), functional = true, onClick = { press(token) }) }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        if (maxHeight < 258.dp && maxWidth > 420.dp) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                readout(Modifier.weight(1f).fillMaxHeight())
                CalculatorKeys(Modifier.weight(1.32f).fillMaxHeight(), ::press)
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                readout(Modifier.fillMaxWidth())
                CalculatorKeys(Modifier.fillMaxWidth().weight(1f), ::press)
            }
        }
        }
    }
}

@Composable
private fun CalculatorReadout(
    calculator: Calculator,
    status: String?,
    modifier: Modifier,
    onCopy: (String) -> Unit,
    onInsert: (String) -> Unit,
) {
    val palette = LocalImePalette.current
    val result = calculator.result
    val detail = status ?: calculator.message ?: calculator.expression.takeIf { result != null }.orEmpty()
    val value = result ?: calculator.expression.ifEmpty { "0" }
    val scroll = rememberScrollState()
    LaunchedEffect(value, scroll.maxValue) {
        if (scroll.maxValue != Int.MAX_VALUE) scroll.scrollTo(scroll.maxValue)
    }
    Column(
        modifier.clip(ImeCardShape).background(palette.card.copy(alpha = 0.96f)).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(detail, Modifier.fillMaxWidth().height(16.dp).padding(horizontal = 6.dp),
            color = palette.onSurface, fontSize = 11.sp, maxLines = 1)
        Box(Modifier.fillMaxWidth().padding(horizontal = 6.dp), contentAlignment = Alignment.CenterEnd) {
            Text(value, Modifier.horizontalScroll(scroll), color = palette.onSurface,
                fontWeight = FontWeight.SemiBold, fontSize = (if (value.length > 14) 22 else 27).sp, maxLines = 1)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            ToolButton("复制", Modifier.weight(1f), functional = true, enabled = result != null) {
                result?.let(onCopy)
            }
            ToolButton("插入结果", Modifier.weight(1.35f), highlighted = true, enabled = result != null) {
                result?.let(onInsert)
            }
        }
    }
}

@Composable
private fun CalculatorKeys(modifier: Modifier, onKey: (String) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        keys.forEach { row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { key ->
                    ToolButton(
                        title = key,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        highlighted = key == "=",
                        functional = key.length == 1 && !key.single().isDigit() && key != ".",
                        fontSize = 18,
                        onClick = { onKey(key) },
                    )
                }
            }
        }
    }
}
