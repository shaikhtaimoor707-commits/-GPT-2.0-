package com.example.llama

import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import java.io.File
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var engine: InferenceEngine
    private var ready = false
    private var generating = false
    private var modelPath = ""
    private var job: Job? = null

    private val chats = mutableListOf<MutableList<Pair<String, Boolean>>>()
    private var currentChat = 0

    private lateinit var root: LinearLayout
    private lateinit var messages: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var send: TextView

    private val purple = Color.rgb(91, 125, 255)
    private val bg = Color.rgb(13, 18, 30)
    private val panel = Color.rgb(27, 36, 53)

    private val picker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                try {
                    status.text = "Importing model..."
                    val file = File(filesDir, "models/gpt2-model.gguf")
                    file.parentFile?.mkdirs()

                    withContext(Dispatchers.IO) {
                        contentResolver.openInputStream(uri).use { source ->
                            requireNotNull(source)
                            file.outputStream().use { output ->
                                source.copyTo(output)
                            }
                        }
                    }

                    modelPath = file.absolutePath
                    getSharedPreferences("gpt2", MODE_PRIVATE)
                        .edit().putString("model", modelPath).apply()

                    loadModel()
                } catch (e: Exception) {
                    status.text = "Import error: ${e.message}"
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        chats.add(mutableListOf())
        buildUI()
        initializeEngine()
    }

    private fun buildUI() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 14, 16, 12)
            setBackgroundColor(bg)
        }

        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = "GPT 2.0"
            textSize = 25f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }

        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(actionButton("＋") { newChat() })
        header.addView(actionButton("☰") { showMenu() })
        root.addView(header)

        status = TextView(this).apply {
            text = "Starting AI..."
            textSize = 12f
            setTextColor(purple)
            setPadding(3, 12, 3, 12)
        }
        root.addView(status)

        scroll = ScrollView(this)
        messages = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(messages)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val composer = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(10, 5, 5, 5)
            background = rounded(panel, 20)
        }

        input = EditText(this).apply {
            hint = "Message GPT 2.0..."
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF9993A8.toInt())
            setBackgroundColor(Color.TRANSPARENT)
            textSize = 15f
            maxLines = 4
        }

        composer.addView(input, LinearLayout.LayoutParams(0, -2, 1f))

        send = TextView(this).apply {
            text = "➤"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(purple, 16)
            setPadding(17, 10, 17, 10)
            setOnClickListener { sendMessage() }
        }
        composer.addView(send)

        root.addView(composer)
        root.addView(TextView(this).apply {
            text = "Created by Taimoor • Offline AI"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(0xFF888095.toInt())
            setPadding(0, 12, 0, 0)
        })

        setContentView(root)
        showMessages()
    }

    private fun actionButton(text: String, action: () -> Unit) =
        TextView(this).apply {
            this.text = text
            textSize = 21f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(panel, 14)
            setPadding(14, 9, 14, 9)
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                marginStart = 8
            }
        }

    private fun rounded(color: Int, radius: Int) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
        }

    private fun initializeEngine() {
        lifecycleScope.launch {
            try {
                engine = withContext(Dispatchers.IO) {
                    AiChat.getInferenceEngine(applicationContext)
                }

                val saved = getSharedPreferences("gpt2", MODE_PRIVATE)
                    .getString("model", "") ?: ""

                if (saved.isNotBlank() && File(saved).exists()) {
                    modelPath = saved
                    loadModel()
                } else {
                    status.text = "Choose your GGUF model from menu"
                }
            } catch (e: Exception) {
                status.text = "Engine error: ${e.message}"
            }
        }
    }

    private fun loadModel() {
        lifecycleScope.launch {
            try {
                status.text = "Loading model..."
                withContext(Dispatchers.Default) {
                    engine.loadModel(modelPath)
                    engine.setSystemPrompt(
                        """You are GPT 2.0, customized by Taimoor, a 10th-grade student from Pakistan.

LANGUAGE RULES:
- Roman Urdu input: reply in Roman Urdu only.
- Urdu script input: reply in Urdu script.
- English input: reply in English.
- Follow explicit language requests.
- Understand Pakistani Roman Urdu.

ACCURACY:
- Check mathematics before answering.
- Use correct grammar and scientific facts.
- Never invent facts.
- Admit uncertainty.
- Keep answers concise.
- Taimoor customized you; he did not create the base model."""
                    )
                }
                ready = true
                status.text = "Model ready • Offline"
            } catch (e: Exception) {
                status.text = "Model error: ${e.message}"
            }
        }
    }

    private fun sendMessage() {
        val question = input.text.toString().trim()
        if (question.isEmpty() || generating) return

        if (!ready) {
            status.text = "Select a model first"
            return
        }

        input.setText("")
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(input.windowToken, 0)

        chats[currentChat].add(question to true)
        chats[currentChat].add("" to false)
        showMessages()

        generating = true
        send.text = "■"
        status.text = "Thinking..."

        job = lifecycleScope.launch {
            try {
                engine.sendUserPrompt(question).collect { token ->
                    val last = chats[currentChat].lastIndex
                    val old = chats[currentChat][last]
                    chats[currentChat][last] = (old.first + token) to false
                    showMessages()
                }
            } catch (e: Exception) {
                status.text = "Error: ${e.message}"
            } finally {
                generating = false
                send.text = "➤"
                status.text = "Model ready • Offline"
            }
        }
    }

    private fun showMessages() {
        if (!::messages.isInitialized) return
        messages.removeAllViews()

        val chat = chats[currentChat]
        if (chat.isEmpty()) {
            messages.addView(TextView(this).apply {
                text = "Welcome to GPT 2.0\n\nYour personal AI assistant.\nAsk questions, learn new things, and get help with your work."
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setPadding(25, 80, 25, 80)
            })
        }

        chat.forEach { item ->
            val row = LinearLayout(this).apply {
                gravity = if (item.second) Gravity.END else Gravity.START
                setPadding(3, 6, 3, 6)
            }
            val bubble = TextView(this).apply {
                text = item.first
                textSize = 15f
                setTextColor(Color.WHITE)
                setPadding(14, 12, 14, 12)
                background = rounded(
                    if (item.second) purple else panel, 17
                )
            }
            row.addView(bubble, LinearLayout.LayoutParams(
                (resources.displayMetrics.widthPixels * 0.82f).toInt(), -2
            ))
            messages.addView(row)
        }
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun newChat() {
        chats.add(mutableListOf())
        currentChat = chats.lastIndex
        showMessages()
    }

    private fun showMenu() {
        val items = arrayOf(
            "New chat",
            "Chat history",
            "Choose AI model",
            "Clear current chat",
            "About GPT 2.0"
        )

        AlertDialog.Builder(this)
            .setTitle("GPT 2.0")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> newChat()
                    1 -> showHistory()
                    2 -> picker.launch(arrayOf("*/*"))
                    3 -> {
                        chats[currentChat].clear()
                        showMessages()
                    }
                    4 -> AlertDialog.Builder(this)
                        .setMessage("GPT 2.0 is an offline AI assistant customized by Taimoor.")
                        .setPositiveButton("OK", null).show()
                }
            }.show()
    }

    private fun showHistory() {
        val names = chats.mapIndexed { index, chat ->
            "Chat ${index + 1}: " + (chat.firstOrNull()?.first?.take(25) ?: "New Chat")
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Chat history")
            .setItems(names) { _, which ->
                currentChat = which
                showMessages()
            }.show()
    }

    override fun onDestroy() {
        job?.cancel()
        if (::engine.isInitialized) engine.destroy()
        super.onDestroy()
    }
}
