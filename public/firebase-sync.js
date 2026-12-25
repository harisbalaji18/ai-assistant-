(function () {
  "use strict";

  const FIREBASE_SDK_VERSION = "11.6.0";
  const DEFAULT_CONFIG = {
    apiKey: "AIzaSyBFOATXb0zHKX1QTbDFdl2UQUS1hj72xLM",
    authDomain: "gen-lang-client-0327028539.firebaseapp.com",
    projectId: "gen-lang-client-0327028539",
    storageBucket: "gen-lang-client-0327028539.firebasestorage.app",
    messagingSenderId: "577022421772",
    databaseId: "ai-studio-android-voxa-1b17f0ec-0f54-4f9e-859b-093cb94c307b",
  };

  const VALID_COMM_STYLES = new Set([
    "BALANCED",
    "CONCISE",
    "DETAILED",
    "FRIENDLY",
    "DIRECT",
  ]);

  let sdk = null;
  let app = null;
  let auth = null;
  let db = null;
  let currentUser = null;
  let unsubscribers = [];
  let hasProfileDoc = false;
  let listeners = null;

  function toFirestoreOutputStyle(webStyle) {
    const s = String(webStyle || "").toUpperCase();
    if (s === "DATA_TABLES") return "DATA_TABLES";
    if (s === "STEP_BY_STEP") return "STEP_BY_STEP";
    if (s === "CONCISE" || s === "CONCISE_FACTS") return "CONCISE_FACTS";
    return "BALANCED";
  }

  function toWebOutputStyle(fsStyle) {
    const s = String(fsStyle || "").toUpperCase();
    if (s === "DATA_TABLES") return "data_tables";
    if (s === "STEP_BY_STEP") return "step_by_step";
    if (s === "CONCISE_FACTS" || s === "CONCISE") return "concise";
    return "balanced";
  }

  function toFirestoreCommStyle(style) {
    const s = String(style || "").trim().toUpperCase();
    return VALID_COMM_STYLES.has(s) ? s : "BALANCED";
  }

  function safeDocId(rawId) {
    const cleaned = String(rawId || "").replace(/[^a-zA-Z0-9_\-]/g, "");
    if (cleaned.length >= 1 && cleaned.length <= 128) return cleaned;
    return "voxa_" + Date.now() + "_" + Math.random().toString(36).slice(2, 10);
  }

  function timestampToMillis(ts) {
    if (!ts) return Date.now();
    if (typeof ts.toMillis === "function") return ts.toMillis();
    if (typeof ts.seconds === "number") return ts.seconds * 1000;
    return Number(ts) || Date.now();
  }

  function detachSnapshots() {
    unsubscribers.forEach((fn) => {
      try {
        fn();
      } catch {
        // Ignore cleanup errors
      }
    });
    unsubscribers = [];
    hasProfileDoc = false;
  }

  async function ensureSdkLoaded(configOverride) {
    if (app && auth && db) return true;
    const cfg = { ...DEFAULT_CONFIG, ...(configOverride || {}) };
    const [appMod, authMod, fsMod] = await Promise.all([
      import(`https://www.gstatic.com/firebasejs/${FIREBASE_SDK_VERSION}/firebase-app.js`),
      import(`https://www.gstatic.com/firebasejs/${FIREBASE_SDK_VERSION}/firebase-auth.js`),
      import(`https://www.gstatic.com/firebasejs/${FIREBASE_SDK_VERSION}/firebase-firestore.js`),
    ]);

    sdk = { appMod, authMod, fsMod };
    const firebaseConfig = {
      apiKey: cfg.apiKey,
      authDomain: cfg.authDomain,
      projectId: cfg.projectId,
      storageBucket: cfg.storageBucket,
      messagingSenderId: cfg.messagingSenderId,
    };

    const existingApps = appMod.getApps();
    app = existingApps.length > 0 ? existingApps[0] : appMod.initializeApp(firebaseConfig);
    auth = authMod.getAuth(app);
    db = fsMod.getFirestore(app, cfg.databaseId);
    return true;
  }

  function attachUserSnapshots(user) {
    detachSnapshots();
    if (!user || !sdk || !db) return;

    const { fsMod } = sdk;
    const uid = user.uid;

    // 1. User Profile
    const profileRef = fsMod.doc(db, "users", uid);
    unsubscribers.push(
      fsMod.onSnapshot(
        profileRef,
        (snap) => {
          hasProfileDoc = snap.exists();
          if (snap.exists()) {
            const d = snap.data() || {};
            listeners?.onProfile?.({
              name: d.fullName || "",
              role: d.roleTitle || "",
              location: d.location || "",
              style: toFirestoreCommStyle(d.communicationStyle),
              goals: d.learningGoals || "",
              details: d.bioNotes || "",
              // Preserve extra Android profile fields in context
              nickname: d.nickname || "",
              languages: d.languages || "",
              skills: d.skills || "",
              dailyRoutine: d.dailyRoutine || "",
              interests: d.interests || "",
            });
          } else {
            listeners?.onProfile?.({
              name: user.displayName || "",
              role: "",
              location: "",
              style: "BALANCED",
              goals: "",
              details: "",
            });
          }
        },
        (err) => listeners?.onError?.("Profile sync failed: " + (err?.message || "check permissions"))
      )
    );

    // 2. Memories
    const memQuery = fsMod.query(
      fsMod.collection(db, "users", uid, "memories"),
      fsMod.orderBy("updatedAt", "desc")
    );
    unsubscribers.push(
      fsMod.onSnapshot(
        memQuery,
        (snap) => {
          const items = snap.docs.map((docSnap) => {
            const d = docSnap.data() || {};
            const title = (d.title || "").trim();
            const detail = (d.detail || "").trim();
            const text =
              detail && title && detail !== title && !detail.startsWith(title)
                ? `${title}: ${detail}`
                : detail || title;
            return {
              id: docSnap.id,
              title,
              detail,
              text,
              category: d.category || "PERSONAL",
              pinned: Boolean(d.pinned),
              updatedAt: timestampToMillis(d.updatedAt),
            };
          });
          listeners?.onMemories?.(items);
        },
        (err) => listeners?.onError?.("Memory sync failed: " + (err?.message || "check permissions"))
      )
    );

    // 3. Custom LLMs
    const llmQuery = fsMod.query(
      fsMod.collection(db, "users", uid, "custom_llms"),
      fsMod.orderBy("updatedAt", "desc")
    );
    unsubscribers.push(
      fsMod.onSnapshot(
        llmQuery,
        (snap) => {
          const items = snap.docs.map((docSnap) => {
            const d = docSnap.data() || {};
            return {
              id: docSnap.id,
              name: d.name || "Custom Assistant",
              tagline: d.tagline || "",
              systemInstructions: d.systemInstructions || "",
              knowledgeData: d.knowledgeData || "",
              outputStyle: toWebOutputStyle(d.outputStyle),
              modelPresetId: d.modelPresetId || "balanced",
              temperature:
                typeof d.temperature === "number"
                  ? Math.max(0, Math.min(1, d.temperature))
                  : 0.7,
              starterPrompts: Array.isArray(d.starterPrompts)
                ? d.starterPrompts.map(String)
                : [],
              updatedAt: timestampToMillis(d.updatedAt),
              isCloud: true,
            };
          });
          listeners?.onCustomLlms?.(items);
        },
        (err) =>
          listeners?.onError?.("Custom LLM sync failed: " + (err?.message || "check permissions"))
      )
    );

    // 4. Conversations metadata
    const convQuery = fsMod.query(
      fsMod.collection(db, "users", uid, "conversations"),
      fsMod.orderBy("updatedAt", "desc")
    );
    unsubscribers.push(
      fsMod.onSnapshot(
        convQuery,
        (snap) => {
          const items = snap.docs.map((docSnap) => {
            const d = docSnap.data() || {};
            return {
              id: docSnap.id,
              title: d.title || "New Chat",
              lastMessagePreview: d.lastMessagePreview || "",
              modeId: d.modeId || "balanced",
              llmId: d.customLlmId ? String(d.customLlmId) : "default",
              pinned: Boolean(d.pinned),
              messageCount: Number(d.messageCount) || 0,
              updatedAt: timestampToMillis(d.updatedAt),
              isCloud: true,
            };
          });
          listeners?.onConversations?.(items);
        },
        (err) =>
          listeners?.onError?.("Chat history sync failed: " + (err?.message || "check permissions"))
      )
    );
  }

  async function init(configOverride, callbacks) {
    listeners = callbacks || {};
    await ensureSdkLoaded(configOverride);
    sdk.authMod.onAuthStateChanged(auth, (user) => {
      currentUser = user || null;
      if (currentUser) {
        attachUserSnapshots(currentUser);
      } else {
        detachSnapshots();
      }
      listeners?.onAuthState?.(
        currentUser
          ? {
              uid: currentUser.uid,
              displayName: currentUser.displayName || "",
              email: currentUser.email || "",
              photoURL: currentUser.photoURL || "",
            }
          : null
      );
    });
  }

  async function signInWithGoogle() {
    await ensureSdkLoaded();
    const provider = new sdk.authMod.GoogleAuthProvider();
    provider.setCustomParameters({ prompt: "select_account" });
    try {
      const result = await sdk.authMod.signInWithPopup(auth, provider);
      return result.user;
    } catch (err) {
      if (err && err.code === "auth/unauthorized-domain") {
        throw new Error(
          `Domain "${window.location.hostname}" is not authorized in Firebase Console -> Authentication -> Settings -> Authorized domains.`
        );
      }
      if (err && err.code === "auth/popup-closed-by-user") {
        throw new Error("Sign-in popup was closed.");
      }
      throw err;
    }
  }

  async function signOut() {
    detachSnapshots();
    if (auth && sdk) {
      await sdk.authMod.signOut(auth);
    }
    currentUser = null;
  }

  function isSignedIn() {
    return Boolean(currentUser && db && sdk);
  }

  async function saveProfile(webProfile) {
    if (!isSignedIn()) return;
    const { fsMod } = sdk;
    const uid = currentUser.uid;
    const ref = fsMod.doc(db, "users", uid);

    const editable = {
      fullName: String(webProfile.name || "").trim().slice(0, 100),
      roleTitle: String(webProfile.role || "").trim().slice(0, 120),
      location: String(webProfile.location || "").trim().slice(0, 100),
      communicationStyle: toFirestoreCommStyle(webProfile.style),
      learningGoals: String(webProfile.goals || "").trim().slice(0, 500),
      bioNotes: String(webProfile.details || "").trim().slice(0, 1000),
      updatedAt: fsMod.serverTimestamp(),
    };

    if (hasProfileDoc) {
      await fsMod.updateDoc(ref, editable);
    } else {
      const existingSnap = await fsMod.getDoc(ref);
      if (existingSnap.exists()) {
        hasProfileDoc = true;
        await fsMod.updateDoc(ref, editable);
      } else {
        await fsMod.setDoc(ref, {
          userId: uid,
          ...editable,
          nickname: "",
          languages: "",
          skills: "",
          dailyRoutine: "",
          interests: "",
          createdAt: fsMod.serverTimestamp(),
        });
        hasProfileDoc = true;
      }
    }
  }

  async function addMemory(factText) {
    if (!isSignedIn()) return null;
    const { fsMod } = sdk;
    const uid = currentUser.uid;
    const detail = String(factText || "").trim().slice(0, 800);
    if (!detail) return null;
    const title = detail.slice(0, 80);
    const id = safeDocId("mem_" + Date.now() + "_" + Math.random().toString(36).slice(2, 8));
    const ref = fsMod.doc(db, "users", uid, "memories", id);
    await fsMod.setDoc(ref, {
      userId: uid,
      title,
      detail,
      category: "PERSONAL",
      pinned: false,
      createdAt: fsMod.serverTimestamp(),
      updatedAt: fsMod.serverTimestamp(),
    });
    return id;
  }

  async function deleteMemory(id) {
    if (!isSignedIn()) return;
    const { fsMod } = sdk;
    await fsMod.deleteDoc(fsMod.doc(db, "users", currentUser.uid, "memories", safeDocId(id)));
  }

  async function saveCustomLlm(llm, isEdit) {
    if (!isSignedIn()) return null;
    const { fsMod } = sdk;
    const uid = currentUser.uid;
    const id = safeDocId(llm.id || "llm_" + Date.now() + "_" + Math.random().toString(36).slice(2, 8));
    const ref = fsMod.doc(db, "users", uid, "custom_llms", id);

    const editable = {
      name: String(llm.name || "Custom Assistant").trim().slice(0, 80),
      tagline: String(llm.tagline || "").trim().slice(0, 160),
      systemInstructions: String(llm.systemInstructions || "Helpful assistant").trim().slice(0, 4000),
      knowledgeData: String(llm.knowledgeData || "").trim().slice(0, 12000),
      modelPresetId: ["fast", "balanced", "deep_think"].includes(llm.modelPresetId)
        ? llm.modelPresetId
        : "balanced",
      outputStyle: toFirestoreOutputStyle(llm.outputStyle),
      temperature: Math.max(0.0, Math.min(1.0, Number(llm.temperature) || 0.7)),
      starterPrompts: Array.isArray(llm.starterPrompts)
        ? llm.starterPrompts.slice(0, 6).map((s) => String(s).slice(0, 120))
        : [],
      updatedAt: fsMod.serverTimestamp(),
    };

    if (isEdit) {
      const snap = await fsMod.getDoc(ref);
      if (snap.exists()) {
        await fsMod.updateDoc(ref, editable);
        return id;
      }
    }

    await fsMod.setDoc(ref, {
      userId: uid,
      ...editable,
      createdAt: fsMod.serverTimestamp(),
    });
    return id;
  }

  async function deleteCustomLlm(id) {
    if (!isSignedIn()) return;
    const { fsMod } = sdk;
    await fsMod.deleteDoc(fsMod.doc(db, "users", currentUser.uid, "custom_llms", safeDocId(id)));
  }

  async function createConversation({ id, title, modeId, customLlmId }) {
    if (!isSignedIn()) return null;
    const { fsMod } = sdk;
    const uid = currentUser.uid;
    const convId = safeDocId(id);
    const ref = fsMod.doc(db, "users", uid, "conversations", convId);
    const payload = {
      userId: uid,
      title: String(title || "New Chat").trim().slice(0, 120) || "New Chat",
      lastMessagePreview: "",
      modeId: String(modeId || "balanced").slice(0, 40),
      customLlmId: customLlmId && customLlmId !== "default" ? String(customLlmId).slice(0, 128) : null,
      messageCount: 0,
      createdAt: fsMod.serverTimestamp(),
      updatedAt: fsMod.serverTimestamp(),
    };
    await fsMod.setDoc(ref, payload);
    return convId;
  }

  async function loadConversationMessages(conversationId) {
    if (!isSignedIn()) return [];
    const { fsMod } = sdk;
    const uid = currentUser.uid;
    const q = fsMod.query(
      fsMod.collection(db, "users", uid, "conversations", safeDocId(conversationId), "messages"),
      fsMod.orderBy("createdAt", "asc")
    );
    const snap = await fsMod.getDocs(q);
    return snap.docs.map((docSnap) => {
      const d = docSnap.data() || {};
      const thumbB64 = typeof d.imageThumbnailBase64 === "string" && d.imageThumbnailBase64.length > 0
        ? d.imageThumbnailBase64
        : null;
      return {
        id: docSnap.id,
        role: d.role === "USER" ? "user" : "model",
        text: d.content || "",
        assistantName: "Voxa",
        imagePreviewUrl: thumbB64 ? `data:image/jpeg;base64,${thumbB64}` : null,
        hasImageAttachment: Boolean(d.hasImageAttachment),
        attachmentName: typeof d.attachmentName === "string" ? d.attachmentName : null,
        citations: Array.isArray(d.citations) ? d.citations : [],
        createdAt: timestampToMillis(d.createdAt),
      };
    });
  }

  async function appendMessage(conversationId, message, convMeta) {
    if (!isSignedIn()) return null;
    const { fsMod } = sdk;
    const uid = currentUser.uid;
    const convId = safeDocId(conversationId);
    const msgId = safeDocId(message.id || "msg_" + Date.now() + "_" + Math.random().toString(36).slice(2, 8));
    const msgRef = fsMod.doc(db, "users", uid, "conversations", convId, "messages", msgId);
    const convRef = fsMod.doc(db, "users", uid, "conversations", convId);

    const content = String(message.text || "").trim().slice(0, 20000);
    if (!content) return null;

    const thumb =
      typeof message.imageThumbnailBase64 === "string" &&
      message.imageThumbnailBase64.length > 0 &&
      message.imageThumbnailBase64.length <= 180000
        ? message.imageThumbnailBase64
        : null;

    const msgPayload = {
      userId: uid,
      role: message.role === "user" ? "USER" : "ASSISTANT",
      content,
      modeId: String(convMeta.modeId || "balanced").slice(0, 40),
      isVoiceOrigin: Boolean(message.isVoiceOrigin),
      hasImageAttachment: Boolean(message.hasImageAttachment || thumb),
      createdAt: fsMod.serverTimestamp(),
    };
    if (thumb) {
      msgPayload.imageThumbnailBase64 = thumb;
    }

    const batch = fsMod.writeBatch(db);
    batch.set(msgRef, msgPayload);
    batch.update(convRef, {
      lastMessagePreview: content.replace(/\s+/g, " ").slice(0, 240),
      modeId: String(convMeta.modeId || "balanced").slice(0, 40),
      customLlmId:
        convMeta.customLlmId && convMeta.customLlmId !== "default"
          ? String(convMeta.customLlmId).slice(0, 128)
          : null,
      messageCount: Math.max(0, Math.min(5000, Number(convMeta.messageCount) || 1)),
      updatedAt: fsMod.serverTimestamp(),
    });
    await batch.commit();
    return msgId;
  }

  async function deleteMessage(conversationId, messageId, remainingCount, fallbackPreview) {
    if (!isSignedIn() || !messageId) return;
    const { fsMod } = sdk;
    const uid = currentUser.uid;
    const convId = safeDocId(conversationId);
    const batch = fsMod.writeBatch(db);
    batch.delete(fsMod.doc(db, "users", uid, "conversations", convId, "messages", safeDocId(messageId)));
    batch.update(fsMod.doc(db, "users", uid, "conversations", convId), {
      lastMessagePreview: String(fallbackPreview || "").replace(/\s+/g, " ").slice(0, 240),
      messageCount: Math.max(0, Math.min(5000, Number(remainingCount) || 0)),
      updatedAt: fsMod.serverTimestamp(),
    });
    await batch.commit();
  }

  async function deleteConversation(conversationId) {
    if (!isSignedIn()) return;
    const { fsMod } = sdk;
    const uid = currentUser.uid;
    const convId = safeDocId(conversationId);
    const msgsSnap = await fsMod.getDocs(
      fsMod.collection(db, "users", uid, "conversations", convId, "messages")
    );
    const docs = msgsSnap.docs;
    for (let i = 0; i < docs.length; i += 400) {
      const batch = fsMod.writeBatch(db);
      docs.slice(i, i + 400).forEach((d) => batch.delete(d.ref));
      await batch.commit();
    }
    await fsMod.deleteDoc(fsMod.doc(db, "users", uid, "conversations", convId));
  }

  window.VoxaCloudSync = {
    init,
    signInWithGoogle,
    signOut,
    isSignedIn,
    saveProfile,
    addMemory,
    deleteMemory,
    saveCustomLlm,
    deleteCustomLlm,
    createConversation,
    loadConversationMessages,
    appendMessage,
    deleteMessage,
    deleteConversation,
  };
})();
