"use strict";

module.exports = async function handler(req, res) {
  if (req.method !== "GET") {
    res.setHeader("Allow", "GET");
    return res.status(405).json({ error: "Method not allowed" });
  }

  const configured = Boolean(
    process.env.GEMINI_API_KEY && process.env.GEMINI_API_KEY.trim().length > 0
  );

  res.setHeader("Cache-Control", "no-store");
  return res.status(200).json({
    ok: true,
    aiConfigured: configured,
    appVersion: "1.1",
    apkPath: "/downloads/Voxa-v1.1.apk",
    apkSizeLabel: "26.5 MB",
  });
};
