"use strict";

const GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models";

const MODEL_CHAINS = {
  fast: ["gemini-2.5-flash-lite", "gemini-2.5-flash"],
  balanced: ["gemini-2.5-flash", "gemini-2.5-flash-lite"],
  deep_think: ["gemini-2.5-pro", "gemini-2.5-flash", "gemini-2.5-flash-lite"],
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
  return Math.max(0, Math.min(1.5, Math.round(num * 100) / 100));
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
      "You are Voxa, a helpful, accurate, and warm personal AI assistant. Answer questions clearly with real, structured data."
    );
  }

  parts.push(
    "Formatting guidelines: Use clear Markdown headings, concise bullet points, and Markdown tables (| Col 1 | Col 2 |) whenever the user asks for data, comparisons, schedules, statistics, or structured breakdowns. Be honest when a fact is uncertain."
  );

  if (outputStyle === "data_tables") {
    parts.push(
      "Output preference: Prioritize clean Markdown data tables with concrete figures, summaries, and structured rows."
    );
  } else if (outputStyle === "concise") {
    parts.push(
      "Output preference: Keep answers concise, direct, and easy to scan in seconds."
    );
  } else if (outputStyle === "step_by_step") {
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

async function callGeminiModel({ apiKey, model, payload }) {
  const endpoint = `${GEMINI_BASE_URL}/${model}:generateContent`;
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 25000);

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
      sanitizedContents.push({ role, parts });
    }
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
  const payload = {
    system_instruction: {
      parts: [{ text: systemText }],
    },
    contents: sanitizedContents,
    generationConfig: {
      temperature,
      maxOutputTokens: presetKey === "fast" ? 2048 : 4096,
    },
  };

  const modelsToTry = MODEL_CHAINS[presetKey];
  let lastErrorMessage = "Unable to generate a response right now.";
  let lastStatus = 502;

  for (const model of modelsToTry) {
    try {
      const result = await callGeminiModel({ apiKey, model, payload });
      if (result.ok) {
        const candidateParts =
          result.data?.candidates?.[0]?.content?.parts || [];
        const replyText = candidateParts
          .map((p) => (typeof p.text === "string" ? p.text : ""))
          .join("")
          .trim();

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

  return res.status(lastStatus >= 400 && lastStatus < 600 ? lastStatus : 502).json({
    error: lastErrorMessage,
  });
};
