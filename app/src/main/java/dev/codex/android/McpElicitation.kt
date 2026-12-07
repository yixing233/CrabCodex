package dev.codex.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.net.URI
import java.time.LocalDate
import java.time.OffsetDateTime

internal class McpElicitationForm(private val schema: JSONObject) {
    val fields: List<Pair<String, JSONObject>> = schema.optJSONObject("properties")?.let { properties ->
        properties.keys().asSequence().map { name -> name to properties.getJSONObject(name) }.toList()
    }.orEmpty()
    private val required = schema.optJSONArray("required")?.let { array -> (0 until array.length()).map { array.getString(it) }.toSet() }.orEmpty()

    init {
        require(schema.string("type") == "object" && fields.size <= 64) { "表单结构需要更新客户端后处理" }
        require(required.all { name -> fields.any { it.first == name } }) { "表单必填字段未定义" }
        require(fields.all { (_, field) -> field.string("type") in setOf("string", "number", "integer", "boolean") }) { "此表单包含尚未接入的字段类型" }
        fields.forEach { (_, field) -> options(field) }
    }

    fun initialValues(): Map<String, String> = fields.associate { (name, field) -> name to if (field.isNull("default")) "" else field.opt("default")?.toString().orEmpty() }
    fun isRequired(name: String) = name in required
    fun options(field: JSONObject): List<Pair<String, String>> {
        if (field.string("type") == "boolean") return listOf("true" to "是", "false" to "否")
        field.optJSONArray("enum")?.let { values ->
            return (0 until values.length()).map { index -> values.getString(index) to (field.optJSONArray("enumNames")?.optString(index).orEmpty().ifBlank { values.getString(index) }) }
        }
        return field.optJSONArray("oneOf")?.objects().orEmpty().map { it.getString("const") to it.string("title", it.getString("const")) }
    }

    fun content(values: Map<String, String>): JSONObject = json().apply {
        fields.forEach { (name, field) ->
            val text = values[name].orEmpty()
            val title = field.string("title", name)
            if (text.isEmpty() && !isRequired(name)) return@forEach
            require(text.isNotEmpty()) { "请填写$title" }
            val value: Any = when (field.string("type")) {
                "boolean" -> { require(text == "true" || text == "false") { "$title 请选择是或否" }; text.toBoolean() }
                "number", "integer" -> {
                    val number = text.toDoubleOrNull()
                    require(number != null && number.isFinite()) { "$title 请输入数字" }
                    require(field.isNull("minimum") || number >= field.getDouble("minimum")) { "$title 小于最小值" }
                    require(field.isNull("maximum") || number <= field.getDouble("maximum")) { "$title 超过最大值" }
                    if (field.string("type") == "integer") requireNotNull(text.toLongOrNull()) { "$title 请输入整数" } else number
                }
                else -> {
                    val count = text.codePointCount(0, text.length)
                    require(field.isNull("minLength") || count >= field.getInt("minLength")) { "$title 内容过短" }
                    require(field.isNull("maxLength") || count <= field.getInt("maxLength")) { "$title 内容过长" }
                    val options = options(field)
                    require(options.isEmpty() || options.any { it.first == text }) { "$title 请选择列出的选项" }
                    val validFormat = runCatching {
                        when (field.string("format")) {
                            "email" -> text.matches(Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))
                            "uri" -> URI(text).isAbsolute
                            "date" -> { LocalDate.parse(text); true }
                            "date-time" -> { OffsetDateTime.parse(text); true }
                            else -> true
                        }
                    }.getOrDefault(false)
                    require(validFormat) { "$title 格式不正确" }
                    text
                }
            }
            put(name, value)
        }
    }
}

@Composable
internal fun McpElicitationDialog(request: ServerRequest, connected: Boolean, busy: Boolean, onReconnect: () -> Unit,
    onOpenUrl: (String) -> Unit, onRespond: (JSONObject) -> Unit) {
    val params = request.params
    val formResult = remember(request.id) { runCatching { McpElicitationForm(params.getJSONObject("requestedSchema")) } }
    val form = formResult.getOrNull()
    val values = remember(request.id) { mutableStateMapOf<String, String>().apply { form?.initialValues()?.let(::putAll) } }
    val content = runCatching { form?.content(values) }
    val urlMode = params.string("mode") == "url"
    val supported = params.string("mode") == "form" && form != null
    AlertDialog(onDismissRequest = {}, title = { Text("MCP · ${params.string("serverName")}") },
        text = {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(params.string("message"))
                if (urlMode) {
                    Text(params.string("url"))
                    OutlinedButton(onClick = { onOpenUrl(params.string("url")) }, enabled = connected && !busy) { Text("打开验证页面") }
                    Text("完成网页操作后，再确认继续。")
                } else if (supported) {
                    form.fields.forEach { (name, field) ->
                        Text(field.string("title", name) + if (form.isRequired(name)) " *" else "（可选）")
                        if (field.string("description").isNotBlank()) Text(field.string("description"))
                        form.options(field).forEach { (value, label) ->
                            OutlinedButton(onClick = { values[name] = value }, modifier = Modifier.fillMaxWidth(), enabled = connected && !busy) { Text(label) }
                        }
                        OutlinedTextField(values[name].orEmpty(), { values[name] = it }, modifier = Modifier.fillMaxWidth().testTag("mcp-field-$name"),
                            enabled = connected && !busy, shape = AppLayout.inputShape)
                    }
                    content.exceptionOrNull()?.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                } else Text(formResult.exceptionOrNull()?.message ?: "此交互模式尚未接入，请取消本次请求。")
            }
        }, confirmButton = {
            if (!connected) Button(onClick = onReconnect, enabled = !busy) { Text("重新连接") }
            else Button(enabled = !busy && (urlMode || (supported && content.getOrNull() != null)), onClick = {
                onRespond(json("action" to "accept").put("content", if (urlMode) JSONObject.NULL else content.getOrThrow()).put("_meta", JSONObject.NULL))
            }) { Text(if (urlMode) "已完成，继续" else "发送回答") }
        }, dismissButton = {
            Row {
                TextButton(enabled = connected && !busy, onClick = { onRespond(json("action" to "decline").put("content", JSONObject.NULL).put("_meta", JSONObject.NULL)) }) { Text("拒绝") }
                TextButton(enabled = connected && !busy, onClick = { onRespond(json("action" to "cancel").put("content", JSONObject.NULL).put("_meta", JSONObject.NULL)) }) { Text("取消") }
            }
        })
}
