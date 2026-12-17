"use strict";

const GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models";

const MODEL_CHAINS = {
  fast: ["gemini-2.5-flash-lite", "gemini-2.5-flash"],
  balanced: ["gemini-2.5-flash", "gemini-2.5-flash-lite"],
  deep_think: ["gemini-2.5-pro", "gemini-2.5-flash"],
};

const ALLOWED_IMAGE_MIMES = new Set(["image/jpeg", "image/png", "image/webp"]);
const MAX_MESSAGES = 24;
const MAX_MESSAGE_CHARS = 12000;
const MAX_INSTRUCTION_CHARS = 8000;
const MAX_KNOWLEDGE_CHARS = 20000;
const MAX_PERSONAL_CHARS = 8000;
const MAX_BASE64_CHARS = 5 * 1024 * 1024;

function clampString(value, maxLen) {
  if (typeof value !== "string") return "";
  return value.trim().slice(0, maxLen);
}

function clampTemperature(value) {
  const num = Number(value);
  if (!Number.isFinite(num)) return 0.7;
  return Math.max(0, Math.min(1.0, Math.round(num * 100) / 100));
}

function normalizeOutputStyle(raw) {
  const s = clampString(raw, 32).toLowerCase();
  if (s === "data_tables") return "data_tables";
  if (s === "concise" || s === "concise_facts") return "concise";
  if (s === "step_by_step") return "step_by_step";
  return "balanced";
}

function buildSystemInstruction({
  customLlmName,
  systemInstruction,
  knowledgeData,
  personalContext,
  outputStyle,
  modelPreset,
}) {
  const parts = [];

  if (customLlmName || systemInstruction) {
    parts.push(
      `You are "${customLlmName || "Custom Assistant"}", a specialized AI assistant built inside Voxa.`
    );
    if (systemInstruction) {
      parts.push(`Core role and rules:\n${systemInstruction}`);
    }
  } else {
    parts.push(
      "You are Voxa, a fast, accurate, and warm personal AI assistant. Answer every question directly in the opening sentence with concrete, helpful facts."
    );
  }

  parts.push(
    "Agent Execution & Formatting Rules: 1) Answer the exact question immediately—skip filler preambles or hedging. 2) Use clean Markdown headings, concise bullet/numbered steps, fenced code blocks for code, and Markdown tables (| Col 1 | Col 2 |) for comparisons, specs, or structured breakdowns. 3) Be honest when a fact is uncertain."
  );

  const normalizedStyle = normalizeOutputStyle(outputStyle);
  if (normalizedStyle === "data_tables") {
    parts.push(
      "Output preference: Prioritize clean Markdown data tables with concrete figures, summaries, and structured rows."
    );
  } else if (normalizedStyle === "concise") {
    parts.push(
      "Output preference: Keep answers concise, direct, and easy to scan in seconds."
    );
  } else if (normalizedStyle === "step_by_step") {
    parts.push(
      "Output preference: Break solutions into clear numbered step-by-step guides with actionable checkpoints."
    );
  }

  if (modelPreset === "deep_think") {
    parts.push(
      "Reasoning depth: Think thoroughly through trade-offs, edge cases, and supporting evidence before presenting a structured answer."
    );
  }

  if (knowledgeData) {
    parts.push(
      `Custom Knowledge Base (treat this as primary domain reference data when relevant):\n${knowledgeData}`
    );
  }

  if (personalContext) {
    parts.push(
      `User's Personal Profile & Saved Memory (personalize answers naturally using these details when helpful):\n${personalContext}`
    );
  }

  return parts.join("\n\n");
}

function parseJsonBody(req) {
  if (!req.body) return {};
  if (typeof req.body === "object") return req.body;
  try {
    return JSON.parse(req.body);
  } catch {
    return null;
  }
}

function buildPayloadForModel(basePayload, model, presetKey) {
  const generationConfig = { ...basePayload.generationConfig };
  if (model === "gemini-2.5-flash" || model === "gemini-2.5-flash-lite") {
    generationConfig.thinkingConfig = {
      thinkingBudget: presetKey === "deep_think" ? 1024 : 0,
    };
  } else if (model === "gemini-2.5-pro") {
    generationConfig.thinkingConfig = {
      thinkingBudget: 1024,
    };
  }
  return {
    ...basePayload,
    generationConfig,
  };
}

function extractAnswerText(candidate) {
  const parts = candidate?.content?.parts || [];
  return parts
    .filter((p) => !p.thought && typeof p.text === "string")
    .map((p) => p.text)
    .join("");
}

async function callGeminiModel({ apiKey, model, payload, timeoutMs = 15000 }) {
  const endpoint = `${GEMINI_BASE_URL}/${model}:generateContent`;
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), timeoutMs);

  try {
    const response = await fetch(endpoint, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "x-goog-api-key": apiKey,
      },
      body: JSON.stringify(payload),
      signal: controller.signal,
    });

    const data = await response.json().catch(() => ({}));
    return { ok: response.ok, status: response.status, data };
  } finally {
    clearTimeout(timeout);
  }
}

async function openGeminiStream({ apiKey, model, payload, timeoutMs = 16000 }) {
  const endpoint = `${GEMINI_BASE_URL}/${model}:streamGenerateContent?alt=sse`;
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), timeoutMs);

  const response = await fetch(endpoint, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "x-goog-api-key": apiKey,
    },
    body: JSON.stringify(payload),
    signal: controller.signal,
  });

  if (!response.ok) {
    clearTimeout(timeout);
    const data = await response.json().catch(() => ({}));
    return { ok: false, status: response.status, data, cleanup: () => {} };
  }

  return {
    ok: true,
    status: response.status,
    response,
    cleanup: () => clearTimeout(timeout),
  };
}

function writeSseEvent(res, obj) {
  res.write(`data: ${JSON.stringify(obj)}\n\n`);
}

async function pipeGeminiSseToResponse(streamResponse, model, res) {
  res.statusCode = 200;
  res.setHeader("Content-Type", "text/event-stream; charset=utf-8");
  res.setHeader("Cache-Control", "no-cache, no-transform");
  res.setHeader("Connection", "keep-alive");
  res.setHeader("X-Accel-Buffering", "no");

  const reader = streamResponse.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";
  let emittedAny = false;
  let lastBlockReason = "";

  const handleParsedEvent = (parsed) => {
    const blockReason = parsed?.promptFeedback?.blockReason;
    if (blockReason) {
      lastBlockReason = String(blockReason);
    }
    const candidate = parsed?.candidates?.[0];
    if (
      candidate?.finishReason &&
      ["SAFETY", "RECITATION", "PROHIBITED_CONTENT", "BLOCKLIST"].includes(
        candidate.finishReason
      )
    ) {
      lastBlockReason = String(candidate.finishReason);
    }
    const delta = extractAnswerText(candidate);
    if (delta) {
      emittedAny = true;
      writeSseEvent(res, { delta, modelUsed: model });
    }
  };

  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;

      buffer += decoder.decode(value, { stream: true });
      const lines = buffer.split("\n");
      buffer = lines.pop() || "";

      for (const rawLine of lines) {
        const line = rawLine.trim();
        if (!line.startsWith("data:")) continue;
        const jsonStr = line.slice(5).trim();
        if (!jsonStr || jsonStr === "[DONE]") continue;
        try {
          handleParsedEvent(JSON.parse(jsonStr));
        } catch {
          // Ignore malformed keepalive chunks
        }
      }
    }

    if (buffer.trim().startsWith("data:")) {
      const jsonStr = buffer.trim().slice(5).trim();
      if (jsonStr && jsonStr !== "[DONE]") {
        try {
          handleParsedEvent(JSON.parse(jsonStr));
        } catch {
          // Ignore trailing partial chunk
        }
      }
    }

    if (!emittedAny) {
      const reasonMsg = lastBlockReason
        ? `Response was filtered (${lastBlockReason}). Please rephrase your question.`
        : "The AI returned an empty reply. Please try rephrasing your question.";
      writeSseEvent(res, { error: reasonMsg });
    } else {
      writeSseEvent(res, { done: true, modelUsed: model });
    }
  } catch (err) {
    writeSseEvent(res, {
      error:
        err && err.name === "AbortError"
          ? "Response timed out before finishing."
          : "Stream interrupted while generating response.",
    });
  } finally {
    try {
      reader.releaseLock();
    } catch {
      // Ignore lock release errors
    }
    res.end();
  }
}

module.exports = async function handler(req, res) {
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return res.status(405).json({ error: "Method not allowed" });
  }

  const apiKey = (process.env.GEMINI_API_KEY || "").trim();
  if (!apiKey) {
    return res.status(503).json({
      error:
        "AI backend is not configured yet. Add GEMINI_API_KEY in Vercel Project Settings -> Environment Variables and redeploy.",
      code: "MISSING_API_KEY",
    });
  }

  const body = parseJsonBody(req);
  if (!body || typeof body !== "object") {
    return res.status(400).json({ error: "Invalid JSON request body." });
  }

  const rawMessages = Array.isArray(body.messages) ? body.messages : [];
  if (rawMessages.length === 0) {
    return res.status(400).json({ error: "At least one message is required." });
  }

  const sanitizedContents = [];
  const recentMessages = rawMessages.slice(-MAX_MESSAGES);

  for (let i = 0; i < recentMessages.length; i++) {
    const item = recentMessages[i];
    if (!item || typeof item !== "object") continue;

    const role = item.role === "model" ? "model" : "user";
    const text = clampString(item.text, MAX_MESSAGE_CHARS);
    const parts = [];

    if (text) {
      parts.push({ text });
    }

    const isLast = i === recentMessages.length - 1;
    if (
      isLast &&
      role === "user" &&
      typeof body.imageData === "string" &&
      body.imageData.length > 0
    ) {
      const mimeType =
        typeof body.imageMimeType === "string" ? body.imageMimeType.trim() : "";
      if (!ALLOWED_IMAGE_MIMES.has(mimeType)) {
        return res.status(400).json({
          error: "Unsupported image format. Please upload a JPEG, PNG, or WebP image.",
        });
      }
      if (body.imageData.length > MAX_BASE64_CHARS) {
        return res.status(400).json({
          error: "Image is too large. Please attach an image under 3.5 MB.",
        });
      }
      parts.push({
        inline_data: {
          mime_type: mimeType,
          data: body.imageData,
        },
      });
    }

    if (parts.length > 0) {
      // Enforce strict alternating user/model turns required by Gemini REST API
      if (sanitizedContents.length === 0) {
        if (role === "user") {
          sanitizedContents.push({ role, parts });
        }
      } else {
        const prev = sanitizedContents[sanitizedContents.length - 1];
        if (prev.role === role) {
          prev.parts = prev.parts.concat(parts);
        } else {
          sanitizedContents.push({ role, parts });
        }
      }
    }
  }

  while (
    sanitizedContents.length > 0 &&
    sanitizedContents[sanitizedContents.length - 1].role !== "user"
  ) {
    sanitizedContents.pop();
  }

  if (sanitizedContents.length === 0) {
    return res.status(400).json({ error: "Message content cannot be empty." });
  }

  const presetKey = Object.prototype.hasOwnProperty.call(
    MODEL_CHAINS,
    body.modelPreset
  )
    ? body.modelPreset
    : "balanced";

  const systemText = buildSystemInstruction({
    customLlmName: clampString(body.customLlmName, 80),
    systemInstruction: clampString(body.systemInstruction, MAX_INSTRUCTION_CHARS),
    knowledgeData: clampString(body.knowledgeData, MAX_KNOWLEDGE_CHARS),
    personalContext: clampString(body.personalContext, MAX_PERSONAL_CHARS),
    outputStyle: clampString(body.outputStyle, 32),
    modelPreset: presetKey,
  });

  const temperature = clampTemperature(body.temperature);
  const basePayload = {
    system_instruction: {
      parts: [{ text: systemText }],
    },
    contents: sanitizedContents,
    generationConfig: {
      temperature,
      topP: 0.92,
      maxOutputTokens: presetKey === "fast" ? 2048 : 4096,
    },
  };

  const wantsStream = body.stream === true;
  const modelsToTry = MODEL_CHAINS[presetKey];
  let lastErrorMessage = "Unable to generate a response right now.";
  let lastStatus = 502;

  if (wantsStream) {
    for (let idx = 0; idx < modelsToTry.length; idx++) {
      const model = modelsToTry[idx];
      const timeoutMs = idx === 0 ? 16000 : 10000;
      const modelPayload = buildPayloadForModel(basePayload, model, presetKey);
      try {
        const opened = await openGeminiStream({
          apiKey,
          model,
          payload: modelPayload,
          timeoutMs,
        });
        if (opened.ok && opened.response && opened.response.body) {
          try {
            await pipeGeminiSseToResponse(opened.response, model, res);
          } finally {
            opened.cleanup();
          }
          return;
        }
        lastStatus = opened.status || 502;
        lastErrorMessage =
          opened.data?.error?.message ||
          `AI provider responded with status ${lastStatus}.`;
        if (lastStatus === 401 || lastStatus === 403) {
          break;
        }
      } catch (err) {
        lastStatus = err && err.name === "AbortError" ? 504 : 502;
        lastErrorMessage =
          err && err.name === "AbortError"
            ? "Request timed out while waiting for AI response."
            : "Network error contacting AI service.";
      }
    }

    return res
      .status(lastStatus >= 400 && lastStatus < 600 ? lastStatus : 502)
      .json({ error: lastErrorMessage });
  }

  for (let idx = 0; idx < modelsToTry.length; idx++) {
    const model = modelsToTry[idx];
    const timeoutMs = idx === 0 ? 16000 : 10000;
    const modelPayload = buildPayloadForModel(basePayload, model, presetKey);
    try {
      const result = await callGeminiModel({
        apiKey,
        model,
        payload: modelPayload,
        timeoutMs,
      });
      if (result.ok) {
        const replyText = extractAnswerText(result.data?.candidates?.[0]).trim();

        if (replyText) {
          res.setHeader("Cache-Control", "no-store");
          return res.status(200).json({
            reply: replyText,
            modelUsed: model,
          });
        }
        lastErrorMessage =
          "The AI returned an empty reply. Please try rephrasing your question.";
        lastStatus = 502;
      } else {
        lastStatus = result.status || 502;
        lastErrorMessage =
          result.data?.error?.message ||
          `AI provider responded with status ${lastStatus}.`;
        if (lastStatus === 400 || lastStatus === 401 || lastStatus === 403) {
          break;
        }
      }
    } catch (err) {
      lastStatus = err && err.name === "AbortError" ? 504 : 502;
      lastErrorMessage =
        err && err.name === "AbortError"
          ? "Request timed out while waiting for AI response."
          : "Network error contacting AI service.";
    }
  }

  return res
    .status(lastStatus >= 400 && lastStatus < 600 ? lastStatus : 502)
    .json({ error: lastErrorMessage });
};
