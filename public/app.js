(function () {
  "use strict";

  const STORAGE_KEYS = {
    CHATS: "voxa_web_chats_v1",
    LLMS: "voxa_web_custom_llms_v1",
    PROFILE: "voxa_web_profile_v1",
    MEMORIES: "voxa_web_memories_v1",
  };

  const DEFAULT_STARTERS = [
    {
      title: "Structured Data Table",
      prompt: "Compare the top 5 cloud hosting platforms in a Markdown data table with pricing, free tier, and best use case.",
    },
    {
      title: "Personal Daily Plan",
      prompt: "Create a focused daily schedule based on my profile, goals, and preferred working style.",
    },
    {
      title: "Deep Research Brief",
      prompt: "Explain how modern LLMs work under the hood with key concepts, metrics, and a quick-reference table.",
    },
    {
      title: "Build a Custom LLM",
      prompt: "Help me design a custom AI assistant for my workflow and suggest the system instructions and knowledge base.",
    },
  ];

  const LLM_TEMPLATES = {
    data_analyst: {
      name: "Data Analyst Pro",
      tagline: "Turns raw questions into clean data tables, benchmarks, and clear metrics.",
      systemInstructions:
        "You are a precision data analyst. Always present comparisons, forecasts, and research using structured Markdown tables followed by concise key takeaways and assumptions.",
      knowledgeData:
        "Preferred reporting style: Lead with an executive summary, include a clear Markdown table with units/sources, and highlight top 3 actionable insights.",
      outputStyle: "data_tables",
      modelPresetId: "balanced",
      temperature: 0.4,
      starterPrompts: [
        "Compare electric vs hybrid SUVs in a detailed 5-row data table",
        "Break down a $4,000 monthly budget using the 50/30/20 rule in a table",
        "List top 6 programming languages with job demand and best use cases",
      ],
    },
    study_tutor: {
      name: "Personal Study Tutor",
      tagline: "Explains hard topics step-by-step with quizzes and memory tricks.",
      systemInstructions:
        "You are an encouraging personal tutor. Explain concepts clearly from first principles, use everyday analogies, provide a quick summary table, and finish with 2 short practice questions.",
      knowledgeData:
        "Teaching method: Start intuitive, then formalize. Never dump walls of jargon without breaking them down.",
      outputStyle: "step_by_step",
      modelPresetId: "balanced",
      temperature: 0.6,
      starterPrompts: [
        "Teach me Big-O notation with simple examples and a cheat-sheet table",
        "Quiz me on world history milestones with 5 progressive questions",
        "Explain neural networks like I am learning them for the first time",
      ],
    },
    code_architect: {
      name: "Code Architect",
      tagline: "Clean architecture, bug fixes, and production-ready code reviews.",
      systemInstructions:
        "You are a senior software architect. Deliver clean, secure, idiomatic code with brief architectural trade-offs and edge-case checks.",
      knowledgeData:
        "Priorities: Simplicity, maintainability, input validation, and clear error handling.",
      outputStyle: "step_by_step",
      modelPresetId: "deep_think",
      temperature: 0.3,
      starterPrompts: [
        "Design a scalable REST API folder structure and error format",
        "Compare SQL vs NoSQL databases in a decision table for a mobile app",
        "Review best practices for securing a Node.js serverless backend",
      ],
    },
  };

  // --- State ---
  let chats = loadJson(STORAGE_KEYS.CHATS, []);
  let customLlms = loadJson(STORAGE_KEYS.LLMS, []);
  let profile = loadJson(STORAGE_KEYS.PROFILE, {
    name: "",
    role: "",
    location: "",
    style: "",
    goals: "",
    details: "",
  });
  let memories = loadJson(STORAGE_KEYS.MEMORIES, []);

  let activeChatId = null;
  let activeLlmId = "default";
  let activePreset = "balanced";
  let currentView = "chat";
  let pendingImage = null; // { dataUrl, base64, mimeType, name }
  let activeAbortController = null;
  let speechRecognition = null;
  let isListening = false;
  let toastTimer = null;

  // --- DOM Refs ---
  const els = {
    sidebar: document.getElementById("sidebar"),
    sidebarBackdrop: document.getElementById("sidebarBackdrop"),
    openSidebarBtn: document.getElementById("openSidebarBtn"),
    closeSidebarBtn: document.getElementById("closeSidebarBtn"),
    newChatBtn: document.getElementById("newChatBtn"),
    navStudioBtn: document.getElementById("navStudioBtn"),
    navMemoryBtn: document.getElementById("navMemoryBtn"),
    quickCreateLlmBtn: document.getElementById("quickCreateLlmBtn"),
    sidebarLlmList: document.getElementById("sidebarLlmList"),
    sidebarChatList: document.getElementById("sidebarChatList"),
    chatSearchInput: document.getElementById("chatSearchInput"),
    assistantSelect: document.getElementById("assistantSelect"),
    presetSelect: document.getElementById("presetSelect"),
    headerStudioBtn: document.getElementById("headerStudioBtn"),
    headerApkBtn: document.getElementById("headerApkBtn"),
    openApkModalBtn: document.getElementById("openApkModalBtn"),
    setupBanner: document.getElementById("setupBanner"),

    chatView: document.getElementById("chatView"),
    studioView: document.getElementById("studioView"),
    memoryView: document.getElementById("memoryView"),

    chatScroll: document.getElementById("chatScroll"),
    welcomeState: document.getElementById("welcomeState"),
    welcomeHeading: document.getElementById("welcomeHeading"),
    welcomeSubtitle: document.getElementById("welcomeSubtitle"),
    starterGrid: document.getElementById("starterGrid"),
    messageList: document.getElementById("messageList"),
    thinkingIndicator: document.getElementById("thinkingIndicator"),
    followUpRow: document.getElementById("followUpRow"),

    chatForm: document.getElementById("chatForm"),
    chatInput: document.getElementById("chatInput"),
    sendBtn: document.getElementById("sendBtn"),
    sendIcon: document.getElementById("sendIcon"),
    stopIcon: document.getElementById("stopIcon"),
    voiceBtn: document.getElementById("voiceBtn"),
    attachImageBtn: document.getElementById("attachImageBtn"),
    imageFileInput: document.getElementById("imageFileInput"),
    imagePreviewBar: document.getElementById("imagePreviewBar"),
    imagePreviewThumb: document.getElementById("imagePreviewThumb"),
    imagePreviewName: document.getElementById("imagePreviewName"),
    removeImageBtn: document.getElementById("removeImageBtn"),

    studioBackBtn: document.getElementById("studioBackBtn"),
    autoBuildInput: document.getElementById("autoBuildInput"),
    autoBuildBtn: document.getElementById("autoBuildBtn"),
    llmFormTitle: document.getElementById("llmFormTitle"),
    resetLlmFormBtn: document.getElementById("resetLlmFormBtn"),
    llmForm: document.getElementById("llmForm"),
    llmEditId: document.getElementById("llmEditId"),
    llmNameInput: document.getElementById("llmNameInput"),
    llmTaglineInput: document.getElementById("llmTaglineInput"),
    llmInstructionsInput: document.getElementById("llmInstructionsInput"),
    llmKnowledgeInput: document.getElementById("llmKnowledgeInput"),
    llmOutputStyleInput: document.getElementById("llmOutputStyleInput"),
    llmPresetInput: document.getElementById("llmPresetInput"),
    llmTempInput: document.getElementById("llmTempInput"),
    llmTempLabel: document.getElementById("llmTempLabel"),
    llmPromptsInput: document.getElementById("llmPromptsInput"),
    studioLlmCards: document.getElementById("studioLlmCards"),

    memoryBackBtn: document.getElementById("memoryBackBtn"),
    profileForm: document.getElementById("profileForm"),
    profName: document.getElementById("profName"),
    profRole: document.getElementById("profRole"),
    profLocation: document.getElementById("profLocation"),
    profStyle: document.getElementById("profStyle"),
    profGoals: document.getElementById("profGoals"),
    profDetails: document.getElementById("profDetails"),
    memoryAddForm: document.getElementById("memoryAddForm"),
    memoryFactInput: document.getElementById("memoryFactInput"),
    memoryVaultList: document.getElementById("memoryVaultList"),
    exportDataBtn: document.getElementById("exportDataBtn"),
    importDataInput: document.getElementById("importDataInput"),

    apkModal: document.getElementById("apkModal"),
    closeApkModalBtn: document.getElementById("closeApkModalBtn"),
    toast: document.getElementById("toast"),
  };

  // --- Utilities ---
  function loadJson(key, fallback) {
    try {
      const raw = localStorage.getItem(key);
      return raw ? JSON.parse(raw) : fallback;
    } catch {
      return fallback;
    }
  }

  function saveJson(key, value) {
    try {
      localStorage.setItem(key, JSON.stringify(value));
    } catch {
      showToast("Storage full — consider exporting and clearing older chats.");
    }
  }

  function uid() {
    if (window.crypto && typeof window.crypto.randomUUID === "function") {
      return window.crypto.randomUUID();
    }
    return "id_" + Date.now() + "_" + Math.random().toString(36).slice(2, 9);
  }

  function showToast(message) {
    els.toast.textContent = message;
    els.toast.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {
      els.toast.hidden = true;
    }, 3000);
  }

  function getActiveLlm() {
    if (activeLlmId === "default") return null;
    return customLlms.find((item) => item.id === activeLlmId) || null;
  }

  function getActiveChat() {
    return chats.find((c) => c.id === activeChatId) || null;
  }

  function buildPersonalContextString() {
    const lines = [];
    if (profile.name) lines.push(`Name: ${profile.name}`);
    if (profile.role) lines.push(`Role/Profession: ${profile.role}`);
    if (profile.location) lines.push(`Location/Timezone: ${profile.location}`);
    if (profile.style) lines.push(`Preferred Answer Style: ${profile.style}`);
    if (profile.goals) lines.push(`Goals & Focus: ${profile.goals}`);
    if (profile.details) lines.push(`Additional Details: ${profile.details}`);
    if (memories.length > 0) {
      lines.push("Saved Personal Facts:");
      memories.forEach((m) => lines.push(`- ${m.text}`));
    }
    return lines.join("\n");
  }

  // --- Safe DOM Markdown + GFM Table Renderer (Zero innerHTML) ---
  function isSafeHttpUrl(url) {
    try {
      const parsed = new URL(url, window.location.origin);
      return parsed.protocol === "https:" || parsed.protocol === "http:";
    } catch {
      return false;
    }
  }

  function appendInlineMarkdown(parent, text) {
    const tokenRegex =
      /(`[^`]+`|\*\*[^*]+\*\*|\*[^*\n]+\*|\[[^\]]+\]\(([^)]+)\))/g;
    let lastIdx = 0;
    let match;

    while ((match = tokenRegex.exec(text)) !== null) {
      if (match.index > lastIdx) {
        parent.appendChild(document.createTextNode(text.slice(lastIdx, match.index)));
      }
      const token = match[0];
      if (token.startsWith("`") && token.endsWith("`")) {
        const code = document.createElement("code");
        code.className = "md-inline-code";
        code.textContent = token.slice(1, -1);
        parent.appendChild(code);
      } else if (token.startsWith("**") && token.endsWith("**")) {
        const strong = document.createElement("strong");
        strong.textContent = token.slice(2, -2);
        parent.appendChild(strong);
      } else if (token.startsWith("*") && token.endsWith("*")) {
        const em = document.createElement("em");
        em.textContent = token.slice(1, -1);
        parent.appendChild(em);
      } else if (token.startsWith("[")) {
        const splitIdx = token.indexOf("](");
        const label = token.slice(1, splitIdx);
        const href = token.slice(splitIdx + 2, -1).trim();
        if (isSafeHttpUrl(href)) {
          const a = document.createElement("a");
          a.className = "md-link";
          a.href = href;
          a.target = "_blank";
          a.rel = "noopener noreferrer";
          a.textContent = label;
          parent.appendChild(a);
        } else {
          parent.appendChild(document.createTextNode(label));
        }
      }
      lastIdx = tokenRegex.lastIndex;
    }

    if (lastIdx < text.length) {
      parent.appendChild(document.createTextNode(text.slice(lastIdx)));
    }
  }

  function isTableRow(line) {
    const t = line.trim();
    return t.includes("|") && t.replace(/\|/g, "").trim().length > 0;
  }

  function isTableSeparator(line) {
    const t = line.trim().replace(/^\|/, "").replace(/\|$/, "");
    const cells = t.split("|").map((c) => c.trim());
    return cells.length >= 2 && cells.every((c) => /^:?-{3,}:?$/.test(c));
  }

  function splitTableCells(line) {
    return line
      .trim()
      .replace(/^\|/, "")
      .replace(/\|$/, "")
      .split("|")
      .map((c) => c.trim());
  }

  function renderMarkdownInto(container, markdownText) {
    container.textContent = "";
    const lines = String(markdownText || "").replace(/\r\n/g, "\n").split("\n");
    let i = 0;

    while (i < lines.length) {
      const line = lines[i];
      const trimmed = line.trim();

      if (!trimmed) {
        i++;
        continue;
      }

      // Fenced code block
      if (trimmed.startsWith("```")) {
        const lang = trimmed.slice(3).trim() || "code";
        const codeLines = [];
        i++;
        while (i < lines.length && !lines[i].trim().startsWith("```")) {
          codeLines.push(lines[i]);
          i++;
        }
        if (i < lines.length) i++;

        const block = document.createElement("div");
        block.className = "md-code-block";

        const header = document.createElement("div");
        header.className = "md-code-header";
        const langSpan = document.createElement("span");
        langSpan.textContent = lang;
        const copyBtn = document.createElement("button");
        copyBtn.type = "button";
        copyBtn.className = "text-link-btn";
        copyBtn.textContent = "Copy";
        const codeText = codeLines.join("\n");
        copyBtn.addEventListener("click", () => {
          navigator.clipboard?.writeText(codeText);
          showToast("Code copied");
        });
        header.append(langSpan, copyBtn);

        const pre = document.createElement("pre");
        pre.className = "md-code-pre";
        const codeEl = document.createElement("code");
        codeEl.textContent = codeText;
        pre.appendChild(codeEl);

        block.append(header, pre);
        container.appendChild(block);
        continue;
      }

      // GFM Data Table
      if (
        isTableRow(line) &&
        i + 1 < lines.length &&
        isTableSeparator(lines[i + 1])
      ) {
        const headers = splitTableCells(line);
        i += 2;
        const rows = [];
        while (i < lines.length && isTableRow(lines[i]) && lines[i].trim() !== "") {
          rows.push(splitTableCells(lines[i]));
          i++;
        }

        const wrap = document.createElement("div");
        wrap.className = "md-table-wrap";
        const table = document.createElement("table");
        table.className = "md-table";

        const thead = document.createElement("thead");
        const headTr = document.createElement("tr");
        headers.forEach((cell) => {
          const th = document.createElement("th");
          appendInlineMarkdown(th, cell);
          headTr.appendChild(th);
        });
        thead.appendChild(headTr);
        table.appendChild(thead);

        const tbody = document.createElement("tbody");
        rows.forEach((row) => {
          const tr = document.createElement("tr");
          for (let c = 0; c < headers.length; c++) {
            const td = document.createElement("td");
            appendInlineMarkdown(td, row[c] || "");
            tr.appendChild(td);
          }
          tbody.appendChild(tr);
        });
        table.appendChild(tbody);
        wrap.appendChild(table);
        container.appendChild(wrap);
        continue;
      }

      // Headings
      const hMatch = trimmed.match(/^(#{1,3})\s+(.+)$/);
      if (hMatch) {
        const level = hMatch[1].length;
        const h = document.createElement(`h${level}`);
        h.className = `md-h${level}`;
        appendInlineMarkdown(h, hMatch[2]);
        container.appendChild(h);
        i++;
        continue;
      }

      // Blockquote
      if (trimmed.startsWith(">")) {
        const quoteLines = [];
        while (i < lines.length && lines[i].trim().startsWith(">")) {
          quoteLines.push(lines[i].trim().replace(/^>\s?/, ""));
          i++;
        }
        const bq = document.createElement("blockquote");
        bq.className = "md-quote";
        appendInlineMarkdown(bq, quoteLines.join(" "));
        container.appendChild(bq);
        continue;
      }

      // Unordered list
      if (/^[-*•]\s+/.test(trimmed)) {
        const ul = document.createElement("ul");
        ul.className = "md-list";
        while (i < lines.length && /^[-*•]\s+/.test(lines[i].trim())) {
          const li = document.createElement("li");
          appendInlineMarkdown(li, lines[i].trim().replace(/^[-*•]\s+/, ""));
          ul.appendChild(li);
          i++;
        }
        container.appendChild(ul);
        continue;
      }

      // Ordered list
      if (/^\d+\.\s+/.test(trimmed)) {
        const ol = document.createElement("ol");
        ol.className = "md-list";
        while (i < lines.length && /^\d+\.\s+/.test(lines[i].trim())) {
          const li = document.createElement("li");
          appendInlineMarkdown(li, lines[i].trim().replace(/^\d+\.\s+/, ""));
          ol.appendChild(li);
          i++;
        }
        container.appendChild(ol);
        continue;
      }

      // Paragraph
      const paraLines = [];
      while (
        i < lines.length &&
        lines[i].trim() !== "" &&
        !lines[i].trim().startsWith("```") &&
        !/^#{1,3}\s+/.test(lines[i].trim()) &&
        !lines[i].trim().startsWith(">") &&
        !/^[-*•]\s+/.test(lines[i].trim()) &&
        !/^\d+\.\s+/.test(lines[i].trim()) &&
        !(isTableRow(lines[i]) && i + 1 < lines.length && isTableSeparator(lines[i + 1]))
      ) {
        paraLines.push(lines[i].trim());
        i++;
      }
      const p = document.createElement("p");
      p.className = "md-p";
      appendInlineMarkdown(p, paraLines.join(" "));
      container.appendChild(p);
    }
  }

  // --- View Switching & Sidebar ---
  function setSidebarOpen(open) {
    els.sidebar.classList.toggle("open", open);
    els.sidebarBackdrop.hidden = !open;
  }

  function switchView(viewName) {
    currentView = viewName;
    els.chatView.hidden = viewName !== "chat";
    els.studioView.hidden = viewName !== "studio";
    els.memoryView.hidden = viewName !== "memory";

    els.navStudioBtn.classList.toggle("active", viewName === "studio");
    els.navMemoryBtn.classList.toggle("active", viewName === "memory");
    setSidebarOpen(false);

    if (viewName === "studio") renderStudioCards();
    if (viewName === "memory") renderMemoryView();
    if (viewName === "chat") renderChatView();
  }

  // --- Render Sidebar & Pickers ---
  function renderAssistantPicker() {
    els.assistantSelect.textContent = "";
    const defOpt = document.createElement("option");
    defOpt.value = "default";
    defOpt.textContent = "Voxa AI (Default)";
    els.assistantSelect.appendChild(defOpt);

    customLlms.forEach((llm) => {
      const opt = document.createElement("option");
      opt.value = llm.id;
      opt.textContent = `Custom: ${llm.name}`;
      els.assistantSelect.appendChild(opt);
    });

    if (activeLlmId !== "default" && !customLlms.some((l) => l.id === activeLlmId)) {
      activeLlmId = "default";
    }
    els.assistantSelect.value = activeLlmId;
    els.presetSelect.value = activePreset;
  }

  function renderSidebarLlms() {
    els.sidebarLlmList.textContent = "";
    if (customLlms.length === 0) {
      const empty = document.createElement("div");
      empty.className = "sidebar-empty";
      empty.textContent = "No custom LLMs yet. Click + New to build one.";
      els.sidebarLlmList.appendChild(empty);
      return;
    }

    customLlms.forEach((llm) => {
      const row = document.createElement("div");
      row.className = "list-row" + (activeLlmId === llm.id && currentView === "chat" ? " active" : "");

      const title = document.createElement("span");
      title.className = "list-row-title";
      title.textContent = llm.name;
      row.appendChild(title);

      row.addEventListener("click", () => {
        activeLlmId = llm.id;
        activePreset = llm.modelPresetId || "balanced";
        activeChatId = null;
        renderAssistantPicker();
        renderSidebarLlms();
        renderSidebarChats();
        switchView("chat");
        showToast(`Switched to ${llm.name}`);
      });

      els.sidebarLlmList.appendChild(row);
    });
  }

  function renderSidebarChats() {
    els.sidebarChatList.textContent = "";
    const query = (els.chatSearchInput.value || "").trim().toLowerCase();
    const filtered = chats
      .filter((c) => !query || c.title.toLowerCase().includes(query))
      .sort((a, b) => b.updatedAt - a.updatedAt);

    if (filtered.length === 0) {
      const empty = document.createElement("div");
      empty.className = "sidebar-empty";
      empty.textContent = query ? "No matching chats." : "Your conversations appear here.";
      els.sidebarChatList.appendChild(empty);
      return;
    }

    filtered.forEach((chat) => {
      const row = document.createElement("div");
      row.className = "list-row" + (chat.id === activeChatId && currentView === "chat" ? " active" : "");

      const title = document.createElement("span");
      title.className = "list-row-title";
      title.textContent = chat.title || "New Chat";

      const delBtn = document.createElement("button");
      delBtn.type = "button";
      delBtn.className = "list-row-del";
      delBtn.setAttribute("aria-label", "Delete chat");
      delBtn.textContent = "✕";
      delBtn.addEventListener("click", (e) => {
        e.stopPropagation();
        chats = chats.filter((c) => c.id !== chat.id);
        saveJson(STORAGE_KEYS.CHATS, chats);
        if (activeChatId === chat.id) activeChatId = null;
        renderSidebarChats();
        renderChatView();
      });

      row.append(title, delBtn);
      row.addEventListener("click", () => {
        activeChatId = chat.id;
        if (chat.llmId && (chat.llmId === "default" || customLlms.some((l) => l.id === chat.llmId))) {
          activeLlmId = chat.llmId;
          renderAssistantPicker();
          renderSidebarLlms();
        }
        renderSidebarChats();
        switchView("chat");
      });

      els.sidebarChatList.appendChild(row);
    });
  }

  // --- Render Chat View ---
  function renderChatView() {
    const chat = getActiveChat();
    const llm = getActiveLlm();

    if (!chat || chat.messages.length === 0) {
      els.welcomeState.hidden = false;
      els.messageList.hidden = true;
      els.followUpRow.hidden = true;

      if (llm) {
        els.welcomeHeading.textContent = llm.name;
        els.welcomeSubtitle.textContent =
          llm.tagline || "Your custom AI assistant with specialized instructions and knowledge.";
      } else {
        els.welcomeHeading.textContent = profile.name
          ? `Hello, ${profile.name}! How can Voxa help?`
          : "Hello! How can Voxa help today?";
        els.welcomeSubtitle.textContent =
          "Ask any question for structured data & tables, switch to a Custom LLM you built, or personalize Voxa with your profile.";
      }

      els.starterGrid.textContent = "";
      const starters =
        llm && Array.isArray(llm.starterPrompts) && llm.starterPrompts.length > 0
          ? llm.starterPrompts.map((p, idx) => ({
              title: `Prompt ${idx + 1}`,
              prompt: p,
            }))
          : DEFAULT_STARTERS;

      starters.forEach((item) => {
        const btn = document.createElement("button");
        btn.type = "button";
        btn.className = "starter-card";

        const title = document.createElement("div");
        title.className = "starter-card-title";
        title.textContent = item.title;

        const prompt = document.createElement("div");
        prompt.className = "starter-card-prompt";
        prompt.textContent = item.prompt;

        btn.append(title, prompt);
        btn.addEventListener("click", () => sendMessage(item.prompt));
        els.starterGrid.appendChild(btn);
      });
      return;
    }

    els.welcomeState.hidden = true;
    els.messageList.hidden = false;
    els.messageList.textContent = "";

    chat.messages.forEach((msg, index) => {
      const row = document.createElement("div");
      row.className = "msg-row " + (msg.role === "user" ? "user" : "model");

      if (msg.role === "user") {
        const bubble = document.createElement("div");
        bubble.className = "msg-bubble-user";
        if (
          typeof msg.imagePreviewUrl === "string" &&
          /^data:image\/(jpeg|png|webp);base64,[A-Za-z0-9+/=]+$/.test(msg.imagePreviewUrl)
        ) {
          const img = document.createElement("img");
          img.src = msg.imagePreviewUrl;
          img.alt = "Uploaded attachment";
          img.className = "msg-user-image";
          bubble.appendChild(img);
        }
        const textNode = document.createElement("div");
        textNode.textContent = msg.text;
        bubble.appendChild(textNode);
        row.appendChild(bubble);
      } else {
        const avatar = document.createElement("div");
        avatar.className = "ai-avatar-dot";
        avatar.textContent = (msg.assistantName || "V").charAt(0).toUpperCase();

        const col = document.createElement("div");
        col.className = "msg-ai-col";

        const meta = document.createElement("div");
        meta.className = "msg-ai-meta";
        const nameEl = document.createElement("span");
        nameEl.className = "msg-ai-name";
        nameEl.textContent = msg.assistantName || "Voxa";
        meta.appendChild(nameEl);
        if (msg.modelUsed) {
          const modelEl = document.createElement("span");
          modelEl.textContent = `• ${msg.modelUsed}`;
          meta.appendChild(modelEl);
        }

        const content = document.createElement("div");
        content.className = "msg-ai-content" + (msg.isError ? " is-error" : "");
        if (msg.isError) {
          content.textContent = msg.text;
        } else {
          renderMarkdownInto(content, msg.text);
        }

        const actions = document.createElement("div");
        actions.className = "msg-actions";

        const copyBtn = document.createElement("button");
        copyBtn.type = "button";
        copyBtn.className = "msg-action-btn";
        copyBtn.textContent = "Copy";
        copyBtn.addEventListener("click", () => {
          navigator.clipboard?.writeText(msg.text);
          showToast("Copied response");
        });
        actions.appendChild(copyBtn);

        if (!msg.isError && "speechSynthesis" in window) {
          const speakBtn = document.createElement("button");
          speakBtn.type = "button";
          speakBtn.className = "msg-action-btn";
          speakBtn.textContent = "Read Aloud";
          speakBtn.addEventListener("click", () => {
            window.speechSynthesis.cancel();
            const clean = msg.text.replace(/[#*`|_]/g, " ");
            const utter = new SpeechSynthesisUtterance(clean);
            window.speechSynthesis.speak(utter);
            showToast("Reading response aloud");
          });
          actions.appendChild(speakBtn);
        }

        if (!msg.isError) {
          const memBtn = document.createElement("button");
          memBtn.type = "button";
          memBtn.className = "msg-action-btn";
          memBtn.textContent = "Save to Memory";
          memBtn.addEventListener("click", () => {
            const snippet = msg.text.replace(/\s+/g, " ").trim().slice(0, 220);
            memories.unshift({ id: uid(), text: snippet });
            saveJson(STORAGE_KEYS.MEMORIES, memories);
            showToast("Saved key note to Personal Memory");
          });
          actions.appendChild(memBtn);
        }

        if (index === chat.messages.length - 1) {
          const regenBtn = document.createElement("button");
          regenBtn.type = "button";
          regenBtn.className = "msg-action-btn";
          regenBtn.textContent = "Regenerate";
          regenBtn.addEventListener("click", () => regenerateLastReply());
          actions.appendChild(regenBtn);
        }

        col.append(meta, content, actions);
        row.append(avatar, col);
      }

      els.messageList.appendChild(row);
    });

    const lastMsg = chat.messages[chat.messages.length - 1];
    els.followUpRow.hidden = !(lastMsg && lastMsg.role === "model" && !lastMsg.isError && !activeAbortController);
    els.chatScroll.scrollTop = els.chatScroll.scrollHeight;
  }

  function setLoadingState(loading) {
    els.thinkingIndicator.hidden = !loading;
    els.sendIcon.hidden = loading;
    els.stopIcon.hidden = !loading;
    els.sendBtn.setAttribute("aria-label", loading ? "Stop generating" : "Send message");
    if (loading) {
      els.followUpRow.hidden = true;
      els.chatScroll.scrollTop = els.chatScroll.scrollHeight;
    }
  }

  // --- Send Message to Vercel /api/chat ---
  async function sendMessage(overrideText) {
    if (activeAbortController) {
      activeAbortController.abort();
      activeAbortController = null;
      setLoadingState(false);
      return;
    }

    const rawText = typeof overrideText === "string" ? overrideText : els.chatInput.value;
    const text = rawText.trim();
    if (!text && !pendingImage) return;

    const llm = getActiveLlm();
    let chat = getActiveChat();
    if (!chat) {
      chat = {
        id: uid(),
        title: (text || "Image question").slice(0, 44),
        llmId: activeLlmId,
        updatedAt: Date.now(),
        messages: [],
      };
      chats.unshift(chat);
      activeChatId = chat.id;
    }

    const attached = pendingImage;
    chat.messages.push({
      role: "user",
      text: text || "Analyze this attached image and explain key details.",
      imagePreviewUrl: attached ? attached.dataUrl : null,
      createdAt: Date.now(),
    });
    chat.updatedAt = Date.now();
    saveJson(STORAGE_KEYS.CHATS, chats);

    els.chatInput.value = "";
    autoResizeTextarea();
    clearPendingImage();
    renderSidebarChats();
    renderChatView();

    await requestAiReply(chat, llm, attached);
  }

  async function regenerateLastReply() {
    if (activeAbortController) return;
    const chat = getActiveChat();
    if (!chat || chat.messages.length === 0) return;
    if (chat.messages[chat.messages.length - 1].role === "model") {
      chat.messages.pop();
      saveJson(STORAGE_KEYS.CHATS, chats);
      renderChatView();
    }
    await requestAiReply(chat, getActiveLlm(), null);
  }

  async function requestAiReply(chat, llm, attachedImage) {
    const controller = new AbortController();
    activeAbortController = controller;
    setLoadingState(true);

    try {
      const apiMessages = chat.messages
        .filter((m) => !m.isError)
        .map((m) => ({ role: m.role, text: m.text }));

      const body = {
        messages: apiMessages,
        modelPreset: activePreset,
        personalContext: buildPersonalContextString(),
        customLlmName: llm ? llm.name : "",
        systemInstruction: llm ? llm.systemInstructions : "",
        knowledgeData: llm ? llm.knowledgeData : "",
        outputStyle: llm ? llm.outputStyle : "balanced",
        temperature: llm ? llm.temperature : 0.7,
      };

      if (attachedImage) {
        body.imageData = attachedImage.base64;
        body.imageMimeType = attachedImage.mimeType;
      }

      const response = await fetch("/api/chat", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
        signal: controller.signal,
      });

      const data = await response.json().catch(() => ({}));
      if (!response.ok) {
        if (data.code === "MISSING_API_KEY") {
          els.setupBanner.hidden = false;
        }
        throw new Error(data.error || `Server error (${response.status})`);
      }

      chat.messages.push({
        role: "model",
        text: data.reply,
        assistantName: llm ? llm.name : "Voxa",
        modelUsed: data.modelUsed || "",
        createdAt: Date.now(),
      });
    } catch (err) {
      if (err && err.name === "AbortError") {
        showToast("Stopped generating");
      } else {
        chat.messages.push({
          role: "model",
          text: err && err.message ? err.message : "Could not reach AI service.",
          assistantName: llm ? llm.name : "Voxa",
          isError: true,
          createdAt: Date.now(),
        });
      }
    } finally {
      activeAbortController = null;
      chat.updatedAt = Date.now();
      saveJson(STORAGE_KEYS.CHATS, chats);
      setLoadingState(false);
      renderChatView();
    }
  }

  // --- Image Attachment ---
  function clearPendingImage() {
    pendingImage = null;
    els.imageFileInput.value = "";
    els.imagePreviewBar.hidden = true;
    els.imagePreviewThumb.src = "";
  }

  function handleImageSelect(file) {
    if (!file) return;
    if (!["image/jpeg", "image/png", "image/webp"].includes(file.type)) {
      showToast("Please select a JPEG, PNG, or WebP image.");
      return;
    }
    if (file.size > 3.5 * 1024 * 1024) {
      showToast("Image must be under 3.5 MB.");
      return;
    }
    const reader = new FileReader();
    reader.onload = () => {
      const dataUrl = String(reader.result || "");
      const base64 = dataUrl.includes(",") ? dataUrl.split(",")[1] : "";
      pendingImage = {
        dataUrl,
        base64,
        mimeType: file.type,
        name: file.name,
      };
      els.imagePreviewThumb.src = dataUrl;
      els.imagePreviewName.textContent = file.name;
      els.imagePreviewBar.hidden = false;
    };
    reader.readAsDataURL(file);
  }

  // --- Voice Dictation (Web Speech API) ---
  function toggleVoiceDictation() {
    const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SpeechRec) {
      showToast("Voice dictation is supported in Chrome, Edge, and Safari.");
      return;
    }

    if (isListening && speechRecognition) {
      speechRecognition.stop();
      return;
    }

    speechRecognition = new SpeechRec();
    speechRecognition.lang = navigator.language || "en-US";
    speechRecognition.interimResults = true;
    speechRecognition.continuous = false;

    const baseText = els.chatInput.value ? els.chatInput.value + " " : "";

    speechRecognition.onstart = () => {
      isListening = true;
      els.voiceBtn.classList.add("recording");
      showToast("Listening...");
    };

    speechRecognition.onresult = (event) => {
      let transcript = "";
      for (let i = 0; i < event.results.length; i++) {
        transcript += event.results[i][0].transcript;
      }
      els.chatInput.value = (baseText + transcript).trim();
      autoResizeTextarea();
    };

    speechRecognition.onerror = () => {
      showToast("Voice capture stopped.");
    };

    speechRecognition.onend = () => {
      isListening = false;
      els.voiceBtn.classList.remove("recording");
    };

    speechRecognition.start();
  }

  // --- Custom LLM Studio ---
  function fillLlmForm(llm, isEdit) {
    els.llmEditId.value = isEdit && llm.id ? llm.id : "";
    els.llmFormTitle.textContent = isEdit ? `Edit: ${llm.name}` : "Create New Custom LLM";
    els.llmNameInput.value = llm.name || "";
    els.llmTaglineInput.value = llm.tagline || "";
    els.llmInstructionsInput.value = llm.systemInstructions || "";
    els.llmKnowledgeInput.value = llm.knowledgeData || "";
    els.llmOutputStyleInput.value = llm.outputStyle || "balanced";
    els.llmPresetInput.value = llm.modelPresetId || "balanced";
    els.llmTempInput.value = String(llm.temperature ?? 0.7);
    els.llmTempLabel.textContent = String(llm.temperature ?? 0.7);
    els.llmPromptsInput.value = Array.isArray(llm.starterPrompts)
      ? llm.starterPrompts.join("\n")
      : "";
  }

  function resetLlmForm() {
    fillLlmForm({}, false);
  }

  function renderStudioCards() {
    els.studioLlmCards.textContent = "";
    if (customLlms.length === 0) {
      const empty = document.createElement("div");
      empty.className = "sidebar-empty";
      empty.textContent =
        "No custom LLMs created yet. Use AI Auto-Build or the form above to build your first personal LLM.";
      els.studioLlmCards.appendChild(empty);
      return;
    }

    customLlms.forEach((llm) => {
      const card = document.createElement("div");
      card.className = "llm-card";

      const name = document.createElement("div");
      name.className = "llm-card-name";
      name.textContent = llm.name;

      const tag = document.createElement("div");
      tag.className = "llm-card-tag";
      tag.textContent = llm.tagline || "Custom specialized AI assistant";

      const pills = document.createElement("div");
      pills.className = "llm-card-pills";
      [llm.outputStyle || "balanced", llm.modelPresetId || "balanced", `Temp ${llm.temperature ?? 0.7}`].forEach(
        (label) => {
          const span = document.createElement("span");
          span.className = "mini-pill";
          span.textContent = label.replace(/_/g, " ");
          pills.appendChild(span);
        }
      );

      const actions = document.createElement("div");
      actions.className = "llm-card-actions";

      const chatBtn = document.createElement("button");
      chatBtn.type = "button";
      chatBtn.className = "btn btn-primary btn-sm";
      chatBtn.textContent = "Chat";
      chatBtn.addEventListener("click", () => {
        activeLlmId = llm.id;
        activePreset = llm.modelPresetId || "balanced";
        activeChatId = null;
        renderAssistantPicker();
        renderSidebarLlms();
        switchView("chat");
      });

      const editBtn = document.createElement("button");
      editBtn.type = "button";
      editBtn.className = "btn btn-outline btn-sm";
      editBtn.textContent = "Edit";
      editBtn.addEventListener("click", () => {
        fillLlmForm(llm, true);
        els.llmNameInput.focus();
      });

      const delBtn = document.createElement("button");
      delBtn.type = "button";
      delBtn.className = "btn btn-danger-ghost btn-sm";
      delBtn.textContent = "Delete";
      delBtn.addEventListener("click", () => {
        customLlms = customLlms.filter((item) => item.id !== llm.id);
        saveJson(STORAGE_KEYS.LLMS, customLlms);
        if (activeLlmId === llm.id) activeLlmId = "default";
        renderAssistantPicker();
        renderSidebarLlms();
        renderStudioCards();
        showToast("Deleted Custom LLM");
      });

      actions.append(chatBtn, editBtn, delBtn);
      card.append(name, tag, pills, actions);
      els.studioLlmCards.appendChild(card);
    });
  }

  async function autoBuildLlm() {
    const idea = els.autoBuildInput.value.trim();
    if (idea.length < 3) {
      showToast("Describe what kind of LLM you want first.");
      els.autoBuildInput.focus();
      return;
    }

    els.autoBuildBtn.disabled = true;
    els.autoBuildBtn.textContent = "Building...";

    try {
      const response = await fetch("/api/build-llm", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ idea }),
      });
      const data = await response.json().catch(() => ({}));
      if (!response.ok) {
        if (data.code === "MISSING_API_KEY") els.setupBanner.hidden = false;
        throw new Error(data.error || "Could not auto-build LLM");
      }
      fillLlmForm(data.blueprint, false);
      showToast("Blueprint ready! Review and click Save & Start Chatting.");
    } catch (err) {
      showToast(err && err.message ? err.message : "Auto-build failed.");
    } finally {
      els.autoBuildBtn.disabled = false;
      els.autoBuildBtn.textContent = "Auto-Generate";
    }
  }

  // --- About Me & Memory Vault ---
  function renderMemoryView() {
    els.profName.value = profile.name || "";
    els.profRole.value = profile.role || "";
    els.profLocation.value = profile.location || "";
    els.profStyle.value = profile.style || "";
    els.profGoals.value = profile.goals || "";
    els.profDetails.value = profile.details || "";

    els.memoryVaultList.textContent = "";
    if (memories.length === 0) {
      const empty = document.createElement("div");
      empty.className = "sidebar-empty";
      empty.textContent = "No saved facts yet. Add facts above or tap Save to Memory on any AI answer.";
      els.memoryVaultList.appendChild(empty);
      return;
    }

    memories.forEach((item) => {
      const row = document.createElement("div");
      row.className = "memory-item";

      const span = document.createElement("span");
      span.textContent = item.text;

      const delBtn = document.createElement("button");
      delBtn.type = "button";
      delBtn.className = "btn btn-danger-ghost btn-sm";
      delBtn.textContent = "Remove";
      delBtn.addEventListener("click", () => {
        memories = memories.filter((m) => m.id !== item.id);
        saveJson(STORAGE_KEYS.MEMORIES, memories);
        renderMemoryView();
      });

      row.append(span, delBtn);
      els.memoryVaultList.appendChild(row);
    });
  }

  function exportWorkspaceBackup() {
    const payload = {
      exportedAt: new Date().toISOString(),
      version: "1.1",
      profile,
      memories,
      customLlms,
      chats: chats.map((c) => ({
        ...c,
        messages: c.messages.map(({ imagePreviewUrl, ...rest }) => rest),
      })),
    };
    const blob = new Blob([JSON.stringify(payload, null, 2)], {
      type: "application/json",
    });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "voxa-backup.json";
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
    showToast("Exported Voxa backup");
  }

  function importWorkspaceBackup(file) {
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      try {
        const parsed = JSON.parse(String(reader.result || "{}"));
        if (parsed.profile && typeof parsed.profile === "object") {
          profile = { ...profile, ...parsed.profile };
          saveJson(STORAGE_KEYS.PROFILE, profile);
        }
        if (Array.isArray(parsed.memories)) {
          memories = parsed.memories
            .filter((m) => m && typeof m.text === "string" && m.text.trim())
            .slice(0, 200)
            .map((m) => ({ id: uid(), text: m.text.trim().slice(0, 500) }));
          saveJson(STORAGE_KEYS.MEMORIES, memories);
        }
        if (Array.isArray(parsed.customLlms)) {
          customLlms = parsed.customLlms
            .filter((l) => l && typeof l.name === "string" && typeof l.systemInstructions === "string")
            .slice(0, 50)
            .map((l) => ({
              id: typeof l.id === "string" ? l.id : uid(),
              name: l.name.trim().slice(0, 60),
              tagline: typeof l.tagline === "string" ? l.tagline.trim().slice(0, 140) : "",
              systemInstructions: l.systemInstructions.trim().slice(0, 4000),
              knowledgeData: typeof l.knowledgeData === "string" ? l.knowledgeData.trim().slice(0, 8000) : "",
              outputStyle: ["balanced", "data_tables", "concise", "step_by_step"].includes(l.outputStyle)
                ? l.outputStyle
                : "balanced",
              modelPresetId: ["fast", "balanced", "deep_think"].includes(l.modelPresetId)
                ? l.modelPresetId
                : "balanced",
              temperature: Math.max(0.1, Math.min(1.2, Number(l.temperature) || 0.7)),
              starterPrompts: Array.isArray(l.starterPrompts)
                ? l.starterPrompts.slice(0, 4).map((p) => String(p).slice(0, 120))
                : [],
              updatedAt: Date.now(),
            }));
          saveJson(STORAGE_KEYS.LLMS, customLlms);
        }
        if (Array.isArray(parsed.chats)) {
          chats = parsed.chats
            .filter((c) => c && Array.isArray(c.messages))
            .slice(0, 100)
            .map((c) => ({
              id: typeof c.id === "string" ? c.id : uid(),
              title: typeof c.title === "string" ? c.title.slice(0, 60) : "Imported Chat",
              llmId: typeof c.llmId === "string" ? c.llmId : "default",
              updatedAt: Number(c.updatedAt) || Date.now(),
              messages: c.messages
                .filter((m) => m && typeof m.text === "string")
                .slice(-50)
                .map((m) => ({
                  role: m.role === "user" ? "user" : "model",
                  text: m.text.slice(0, 12000),
                  assistantName: typeof m.assistantName === "string" ? m.assistantName.slice(0, 60) : "Voxa",
                  modelUsed: typeof m.modelUsed === "string" ? m.modelUsed.slice(0, 40) : "",
                  isError: Boolean(m.isError),
                  createdAt: Number(m.createdAt) || Date.now(),
                })),
            }));
          saveJson(STORAGE_KEYS.CHATS, chats);
        }
        renderAssistantPicker();
        renderSidebarLlms();
        renderSidebarChats();
        renderMemoryView();
        showToast("Backup restored successfully");
      } catch {
        showToast("Invalid backup file.");
      }
    };
    reader.readAsText(file);
  }

  // --- Helpers ---
  function autoResizeTextarea() {
    els.chatInput.style.height = "auto";
    els.chatInput.style.height = Math.min(els.chatInput.scrollHeight, 160) + "px";
  }

  async function checkBackendHealth() {
    try {
      const res = await fetch("/api/health");
      if (!res.ok) return;
      const data = await res.json();
      if (data && data.aiConfigured === false) {
        els.setupBanner.hidden = false;
      }
    } catch {
      // Ignore if opened statically without API server
    }
  }

  // --- Event Listeners ---
  els.openSidebarBtn.addEventListener("click", () => setSidebarOpen(true));
  els.closeSidebarBtn.addEventListener("click", () => setSidebarOpen(false));
  els.sidebarBackdrop.addEventListener("click", () => setSidebarOpen(false));

  els.newChatBtn.addEventListener("click", () => {
    activeChatId = null;
    renderSidebarChats();
    switchView("chat");
    els.chatInput.focus();
  });

  els.navStudioBtn.addEventListener("click", () => switchView("studio"));
  els.headerStudioBtn.addEventListener("click", () => switchView("studio"));
  els.quickCreateLlmBtn.addEventListener("click", () => {
    resetLlmForm();
    switchView("studio");
  });
  els.studioBackBtn.addEventListener("click", () => switchView("chat"));

  els.navMemoryBtn.addEventListener("click", () => switchView("memory"));
  els.memoryBackBtn.addEventListener("click", () => switchView("chat"));

  els.assistantSelect.addEventListener("change", (e) => {
    activeLlmId = e.target.value;
    const llm = getActiveLlm();
    if (llm && llm.modelPresetId) {
      activePreset = llm.modelPresetId;
      els.presetSelect.value = activePreset;
    }
    activeChatId = null;
    renderSidebarLlms();
    renderSidebarChats();
    switchView("chat");
  });

  els.presetSelect.addEventListener("change", (e) => {
    activePreset = e.target.value;
    showToast(`Mode: ${e.target.options[e.target.selectedIndex].text}`);
  });

  els.chatSearchInput.addEventListener("input", renderSidebarChats);

  els.chatForm.addEventListener("submit", (e) => {
    e.preventDefault();
    sendMessage();
  });

  els.chatInput.addEventListener("input", autoResizeTextarea);
  els.chatInput.addEventListener("keydown", (e) => {
    if (e.key === "Enter" && !e.shiftKey) {
      e.preventDefault();
      sendMessage();
    }
  });

  els.attachImageBtn.addEventListener("click", () => els.imageFileInput.click());
  els.imageFileInput.addEventListener("change", (e) => {
    if (e.target.files && e.target.files[0]) {
      handleImageSelect(e.target.files[0]);
    }
  });
  els.removeImageBtn.addEventListener("click", clearPendingImage);
  els.voiceBtn.addEventListener("click", toggleVoiceDictation);

  els.followUpRow.querySelectorAll("[data-followup]").forEach((btn) => {
    btn.addEventListener("click", () => sendMessage(btn.getAttribute("data-followup")));
  });

  // Studio events
  els.autoBuildBtn.addEventListener("click", autoBuildLlm);
  els.resetLlmFormBtn.addEventListener("click", resetLlmForm);
  els.llmTempInput.addEventListener("input", (e) => {
    els.llmTempLabel.textContent = e.target.value;
  });

  document.querySelectorAll("[data-template]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const tpl = LLM_TEMPLATES[btn.getAttribute("data-template")];
      if (tpl) {
        fillLlmForm(tpl, false);
        showToast(`Loaded ${tpl.name} template`);
      }
    });
  });

  els.llmForm.addEventListener("submit", (e) => {
    e.preventDefault();
    const name = els.llmNameInput.value.trim();
    const instructions = els.llmInstructionsInput.value.trim();
    if (!name || !instructions) {
      showToast("Name and System Instructions are required.");
      return;
    }

    const editId = els.llmEditId.value.trim();
    const prompts = els.llmPromptsInput.value
      .split("\n")
      .map((s) => s.trim())
      .filter(Boolean)
      .slice(0, 4);

    const record = {
      id: editId || uid(),
      name,
      tagline: els.llmTaglineInput.value.trim(),
      systemInstructions: instructions,
      knowledgeData: els.llmKnowledgeInput.value.trim(),
      outputStyle: els.llmOutputStyleInput.value,
      modelPresetId: els.llmPresetInput.value,
      temperature: Number(els.llmTempInput.value) || 0.7,
      starterPrompts: prompts,
      updatedAt: Date.now(),
    };

    if (editId) {
      customLlms = customLlms.map((l) => (l.id === editId ? record : l));
    } else {
      customLlms.unshift(record);
    }

    saveJson(STORAGE_KEYS.LLMS, customLlms);
    activeLlmId = record.id;
    activePreset = record.modelPresetId;
    activeChatId = null;
    resetLlmForm();
    renderAssistantPicker();
    renderSidebarLlms();
    renderStudioCards();
    switchView("chat");
    showToast(`${record.name} is ready!`);
  });

  // Profile & Memory events
  els.profileForm.addEventListener("submit", (e) => {
    e.preventDefault();
    profile = {
      name: els.profName.value.trim(),
      role: els.profRole.value.trim(),
      location: els.profLocation.value.trim(),
      style: els.profStyle.value.trim(),
      goals: els.profGoals.value.trim(),
      details: els.profDetails.value.trim(),
    };
    saveJson(STORAGE_KEYS.PROFILE, profile);
    showToast("Personal profile saved");
  });

  els.memoryAddForm.addEventListener("submit", (e) => {
    e.preventDefault();
    const fact = els.memoryFactInput.value.trim();
    if (!fact) return;
    memories.unshift({ id: uid(), text: fact });
    saveJson(STORAGE_KEYS.MEMORIES, memories);
    els.memoryFactInput.value = "";
    renderMemoryView();
    showToast("Added to Memory Vault");
  });

  els.exportDataBtn.addEventListener("click", exportWorkspaceBackup);
  els.importDataInput.addEventListener("change", (e) => {
    if (e.target.files && e.target.files[0]) {
      importWorkspaceBackup(e.target.files[0]);
      e.target.value = "";
    }
  });

  // APK Modal events
  function setApkModalOpen(open) {
    els.apkModal.hidden = !open;
  }

  els.headerApkBtn.addEventListener("click", () => setApkModalOpen(true));
  els.openApkModalBtn.addEventListener("click", () => setApkModalOpen(true));
  els.closeApkModalBtn.addEventListener("click", () => setApkModalOpen(false));
  els.apkModal.addEventListener("click", (e) => {
    if (e.target === els.apkModal) setApkModalOpen(false);
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && !els.apkModal.hidden) setApkModalOpen(false);
  });

  // --- Init ---
  renderAssistantPicker();
  renderSidebarLlms();
  renderSidebarChats();
  renderChatView();
  checkBackendHealth();
})();
