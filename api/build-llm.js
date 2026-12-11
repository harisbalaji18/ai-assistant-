"use strict";

const GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models";
const BUILDER_MODELS = [
  "gemini-4-hydrogen",
  "gemini-3.5-flash-lite",
  "gemini-2.5-flash",
];

function parseJsonBody(req) {
  if (!req.body) return {};
  if (typeof req.body === "object") return req.body;
  try {
    return JSON.parse(req.body);
  } catch {
    return null;
  }
}

const BLUEPRINT_SCHEMA = {
  type: "OBJECT",
  properties: {
    name: {
      type: "STRING",
      description: "Short, catchy 2-3 word assistant name",
    },
    tagline: {
      type: "STRING",
      description: "One-sentence description of what this custom LLM does",
    },
    systemInstructions: {
      type: "STRING",
      description:
        "Detailed system prompt defining persona, expertise, tone, and formatting rules",
    },
    knowledgeTemplate: {
      type: "STRING",
      description:
        "Structured starter knowledge notes or reference facts relevant to this domain",
    },
    outputStyle: {
      type: "STRING",
      enum: ["balanced", "data_tables", "concise", "step_by_step"],
    },
    modelPresetId: {
      type: "STRING",
      enum: ["fast", "balanced", "deep_think"],
    },
    temperature: {
      type: "NUMBER",
      description: "Creativity value between 0.1 and 1.0",
    },
    starterPrompts: {
      type: "ARRAY",
      items: { type: "STRING" },
      description: "Three short example prompts the user can tap right away",
    },
  },
  required: [
    "name",
    "tagline",
    "systemInstructions",
    "knowledgeTemplate",
    "outputStyle",
    "modelPresetId",
    "temperature",
    "starterPrompts",
  ],
};

function buildPayloadForModel(idea, model) {
  const generationConfig = {
    temperature: 0.65,
    responseMimeType: "application/json",
    responseSchema: BLUEPRINT_SCHEMA,
  };
  if (model === "gemini-4-hydrogen") {
    generationConfig.thinkingConfig = { thinkingLevel: "LOW" };
  } else if (model === "gemini-3.5-flash-lite") {
    generationConfig.thinkingConfig = { thinkingLevel: "MINIMAL" };
  }
  return {
    contents: [
      {
        role: "user",
        parts: [
          {
            text: `Design a complete, high-utility custom LLM assistant blueprint for this user request:\n"${idea}"\n\nInclude realistic starter knowledge notes and 3 useful starter prompts.`,
          },
        ],
      },
    ],
    generationConfig,
  };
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
        "Add GEMINI_API_KEY in Vercel Project Settings -> Environment Variables to use AI Auto-Build.",
      code: "MISSING_API_KEY",
    });
  }

  const body = parseJsonBody(req);
  const idea =
    body && typeof body.idea === "string" ? body.idea.trim().slice(0, 1000) : "";
  if (idea.length < 3) {
    return res.status(400).json({
      error: "Please describe the custom AI assistant you want to create.",
    });
  }

  let lastError = "Could not generate a custom LLM blueprint right now.";

  for (const model of BUILDER_MODELS) {
    try {
      const controller = new AbortController();
      const timeout = setTimeout(() => controller.abort(), 22000);
      const response = await fetch(`${GEMINI_BASE_URL}/${model}:generateContent`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "x-goog-api-key": apiKey,
        },
        body: JSON.stringify(buildPayloadForModel(idea, model)),
        signal: controller.signal,
      });
      clearTimeout(timeout);

      const data = await response.json().catch(() => ({}));
      if (!response.ok) {
        lastError = data?.error?.message || `AI service error (${response.status})`;
        if (response.status === 401 || response.status === 403) break;
        continue;
      }

      const parts = data?.candidates?.[0]?.content?.parts || [];
      const rawText = parts
        .filter((p) => !p.thought && typeof p.text === "string")
        .map((p) => p.text)
        .join("");
      const parsed = JSON.parse(rawText);

      const blueprint = {
        name: String(parsed.name || "Custom Assistant").slice(0, 80),
        tagline: String(parsed.tagline || "").slice(0, 160),
        systemInstructions: String(parsed.systemInstructions || "").slice(0, 4000),
        knowledgeData: String(parsed.knowledgeTemplate || "").slice(0, 12000),
        outputStyle: ["balanced", "data_tables", "concise", "step_by_step"].includes(
          parsed.outputStyle
        )
          ? parsed.outputStyle
          : "balanced",
        modelPresetId: ["fast", "balanced", "deep_think"].includes(
          parsed.modelPresetId
        )
          ? parsed.modelPresetId
          : "balanced",
        temperature: Math.max(
          0.1,
          Math.min(1.0, Math.round((Number(parsed.temperature) || 0.7) * 10) / 10)
        ),
        starterPrompts: Array.isArray(parsed.starterPrompts)
          ? parsed.starterPrompts.slice(0, 4).map((s) => String(s).slice(0, 120))
          : [],
      };

      res.setHeader("Cache-Control", "no-store");
      return res.status(200).json({ blueprint });
    } catch (err) {
      lastError =
        err && err.name === "AbortError"
          ? "Blueprint generation timed out."
          : "Failed to build LLM blueprint.";
    }
  }

  return res.status(502).json({ error: lastError });
};
