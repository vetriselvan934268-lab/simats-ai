const tokenKey = "nexora.session";
const publicSite = document.querySelector("#publicSite");
const portalApp = document.querySelector("#portalApp");
const loginDialog = document.querySelector("#loginDialog");
const toast = document.querySelector("#toast");
let toastTimer;

async function api(url, options = {}) {
  const headers = { "Content-Type": "application/json", ...options.headers };
  const token = sessionStorage.getItem(tokenKey);
  if (token) headers.Authorization = `Bearer ${token}`;
  const response = await fetch(url, { ...options, headers });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.error || "Something went wrong. Please try again.");
  return data;
}

function setMessage(elementId, message, isError = false) {
  const element = document.getElementById(elementId);
  if (!element) return;
  element.textContent = message;
  element.style.color = isError ? "#f0a08a" : "";
}

function showToast(message) {
  toast.textContent = message;
  toast.classList.add("visible");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toast.classList.remove("visible"), 3500);
}

function setBusy(form, busy) {
  const button = form.querySelector("button[type='submit']");
  if (button) button.disabled = busy;
}

function formatDate(value) {
  return new Intl.DateTimeFormat(undefined, { month: "short", day: "numeric", year: "numeric" }).format(new Date(value));
}

function appendText(parent, tag, className, text) {
  const element = document.createElement(tag);
  if (className) element.className = className;
  element.textContent = text;
  parent.append(element);
  return element;
}

function renderAnnouncements(announcements) {
  const list = document.getElementById("announcementList");
  list.replaceChildren();
  if (announcements.length === 0) {
    appendText(list, "p", "empty-state", "There are no updates yet. Check back here for the latest campus notes.");
    return;
  }
  for (const announcement of announcements) {
    const card = document.createElement("article");
    card.className = "announcement-card";
    appendText(card, "span", "announcement-date", `${formatDate(announcement.createdAt)} / ${announcement.author}`);
    appendText(card, "h3", "", announcement.title);
    appendText(card, "p", "", announcement.body);
    list.append(card);
  }
}

async function loadPortal(user) {
  publicSite.hidden = true;
  portalApp.hidden = false;
  document.getElementById("userName").textContent = user.fullName;
  document.getElementById("userRole").textContent = user.role.toUpperCase();
  document.getElementById("userInitials").textContent = user.fullName.trim().charAt(0).toUpperCase();
  document.getElementById("assistantName").textContent = user.fullName.split(" ")[0];
  const isAdmin = user.role === "admin";
  document.getElementById("adminWorkspace").hidden = !isAdmin;
  document.getElementById("studentWorkspace").hidden = isAdmin;

  try {
    const announcements = await api("/api/announcements");
    renderAnnouncements(announcements);
  } catch (error) {
    const list = document.getElementById("announcementList");
    list.replaceChildren();
    appendText(list, "p", "empty-state", error.message);
  }

  if (isAdmin) await loadStudents();
  window.scrollTo({ top: 0, behavior: "smooth" });
}

async function loadStudents() {
  const rows = document.getElementById("studentRows");
  try {
    const students = await api("/api/admin/students");
    document.getElementById("studentCount").textContent = `${students.length} ACCOUNT${students.length === 1 ? "" : "S"}`;
    rows.replaceChildren();
    if (students.length === 0) {
      const row = rows.insertRow();
      const cell = row.insertCell();
      cell.colSpan = 3;
      cell.textContent = "No student accounts yet.";
      return;
    }
    for (const student of students) {
      const row = rows.insertRow();
      row.insertCell().textContent = student.fullName;
      row.insertCell().textContent = student.email;
      row.insertCell().textContent = formatDate(student.createdAt);
    }
  } catch (error) {
    rows.replaceChildren();
    const row = rows.insertRow();
    const cell = row.insertCell();
    cell.colSpan = 3;
    cell.textContent = error.message;
  }
}

for (const button of document.querySelectorAll("[data-open-login]")) {
  button.addEventListener("click", () => {
    setMessage("loginMessage", "");
    loginDialog.showModal();
    loginDialog.querySelector("input[name='email']").focus();
  });
}

document.getElementById("closeDialog").addEventListener("click", () => loginDialog.close());
loginDialog.addEventListener("click", (event) => {
  if (event.target === loginDialog) loginDialog.close();
});

document.getElementById("loginForm").addEventListener("submit", async (event) => {
  event.preventDefault();
  const form = event.currentTarget;
  setMessage("loginMessage", "");
  setBusy(form, true);
  try {
    const credentials = Object.fromEntries(new FormData(form));
    const result = await api("/api/auth/login", { method: "POST", body: JSON.stringify(credentials) });
    sessionStorage.setItem(tokenKey, result.token);
    form.reset();
    loginDialog.close();
    await loadPortal(result.user);
  } catch (error) {
    setMessage("loginMessage", error.message, true);
  } finally {
    setBusy(form, false);
  }
});

document.getElementById("logoutButton").addEventListener("click", () => {
  sessionStorage.removeItem(tokenKey);
  portalApp.hidden = true;
  publicSite.hidden = false;
  window.scrollTo({ top: 0, behavior: "smooth" });
});

document.getElementById("backToSite").addEventListener("click", () => {
  sessionStorage.removeItem(tokenKey);
  portalApp.hidden = true;
  publicSite.hidden = false;
});

document.getElementById("studentForm").addEventListener("submit", async (event) => {
  event.preventDefault();
  const form = event.currentTarget;
  setMessage("studentMessage", "");
  setBusy(form, true);
  try {
    const details = Object.fromEntries(new FormData(form));
    await api("/api/admin/students", { method: "POST", body: JSON.stringify(details) });
    form.reset();
    showToast("Student access created. Share the temporary password privately.");
    setMessage("studentMessage", "Account created. The student can now sign in.");
    await loadStudents();
  } catch (error) {
    setMessage("studentMessage", error.message, true);
  } finally {
    setBusy(form, false);
  }
});

document.getElementById("announcementForm").addEventListener("submit", async (event) => {
  event.preventDefault();
  const form = event.currentTarget;
  setMessage("announcementMessage", "");
  setBusy(form, true);
  try {
    const update = Object.fromEntries(new FormData(form));
    await api("/api/admin/announcements", { method: "POST", body: JSON.stringify(update) });
    form.reset();
    setMessage("announcementMessage", "Update published for signed-in students.");
    showToast("Campus update published.");
  } catch (error) {
    setMessage("announcementMessage", error.message, true);
  } finally {
    setBusy(form, false);
  }
});

document.getElementById("passwordForm").addEventListener("submit", async (event) => {
  event.preventDefault();
  const form = event.currentTarget;
  setMessage("passwordMessage", "");
  setBusy(form, true);
  try {
    await api("/api/auth/password", { method: "PATCH", body: JSON.stringify(Object.fromEntries(new FormData(form))) });
    form.reset();
    setMessage("passwordMessage", "Your password has been updated.");
  } catch (error) {
    setMessage("passwordMessage", error.message, true);
  } finally {
    setBusy(form, false);
  }
});

document.getElementById("chatForm").addEventListener("submit", async (event) => {
  event.preventDefault();
  const form = event.currentTarget;
  const input = form.elements.message;
  const prompt = input.value.trim();
  if (!prompt) return;
  const messages = document.getElementById("chatMessages");
  appendText(messages, "p", "user-message", prompt);
  input.value = "";
  setMessage("chatMessage", "Thinking...");
  setBusy(form, true);
  try {
    const result = await api("/api/ai/chat", { method: "POST", body: JSON.stringify({ message: prompt }) });
    appendText(messages, "p", "assistant-reply", result.reply);
    setMessage("chatMessage", "");
  } catch (error) {
    setMessage("chatMessage", error.message, true);
  } finally {
    setBusy(form, false);
    messages.scrollTop = messages.scrollHeight;
    input.focus();
  }
});

document.getElementById("contactForm").addEventListener("submit", async (event) => {
  event.preventDefault();
  const form = event.currentTarget;
  setMessage("contactMessage", "");
  setBusy(form, true);
  try {
    const result = await api("/api/contact", { method: "POST", body: JSON.stringify(Object.fromEntries(new FormData(form))) });
    form.reset();
    setMessage("contactMessage", result.message);
  } catch (error) {
    setMessage("contactMessage", error.message, true);
  } finally {
    setBusy(form, false);
  }
});

document.getElementById("year").textContent = new Date().getFullYear();
document.getElementById("newsletterForm").addEventListener("submit", async (event) => {
  event.preventDefault();
  const form = event.currentTarget;
  setMessage("newsletterMessage", "");
  setBusy(form, true);
  try {
    const result = await api("/api/newsletter", { method: "POST", body: JSON.stringify(Object.fromEntries(new FormData(form))) });
    form.reset();
    setMessage("newsletterMessage", result.message);
  } catch (error) {
    setMessage("newsletterMessage", error.message, true);
  } finally {
    setBusy(form, false);
  }
});
const topbar = document.getElementById("topbar");
window.addEventListener("scroll", () => topbar.classList.toggle("scrolled", window.scrollY > 26), { passive: true });
const menuToggle = document.getElementById("menuToggle");
menuToggle.addEventListener("click", () => {
  const isOpen = document.getElementById("mainNav").classList.toggle("open");
  menuToggle.setAttribute("aria-expanded", String(isOpen));
  menuToggle.setAttribute("aria-label", isOpen ? "Close navigation" : "Open navigation");
});
for (const link of document.querySelectorAll(".main-nav a")) {
  link.addEventListener("click", () => {
    document.getElementById("mainNav").classList.remove("open");
    menuToggle.setAttribute("aria-expanded", "false");
    menuToggle.setAttribute("aria-label", "Open navigation");
  });
}

const canvas = document.getElementById("particleField");
const context = canvas.getContext("2d");
const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
let particles = [];
let animationFrame;
function resizeParticles() {
  const ratio = Math.min(window.devicePixelRatio || 1, 1.5);
  canvas.width = Math.floor(canvas.clientWidth * ratio);
  canvas.height = Math.floor(canvas.clientHeight * ratio);
  context.setTransform(ratio, 0, 0, ratio, 0, 0);
  const count = Math.min(60, Math.floor(canvas.clientWidth * canvas.clientHeight / 22000));
  particles = Array.from({ length: count }, () => ({
    x: Math.random() * canvas.clientWidth,
    y: Math.random() * canvas.clientHeight,
    radius: Math.random() * 1.3 + .35,
    speed: Math.random() * .22 + .06,
    alpha: Math.random() * .4 + .1,
  }));
  if (reducedMotion) drawParticles(false);
}
function drawParticles(animate = true) {
  context.clearRect(0, 0, canvas.clientWidth, canvas.clientHeight);
  for (const particle of particles) {
    context.beginPath();
    context.arc(particle.x, particle.y, particle.radius, 0, Math.PI * 2);
    context.fillStyle = `rgba(169, 255, 223, ${particle.alpha})`;
    context.fill();
    if (animate) {
      particle.y -= particle.speed;
      if (particle.y < -2) {
        particle.y = canvas.clientHeight + 2;
        particle.x = Math.random() * canvas.clientWidth;
      }
    }
  }
  if (animate) animationFrame = requestAnimationFrame(() => drawParticles(true));
}
if (context) {
  resizeParticles();
  if (!reducedMotion) drawParticles();
  window.addEventListener("resize", () => {
    cancelAnimationFrame(animationFrame);
    resizeParticles();
    if (!reducedMotion) drawParticles();
  }, { passive: true });
}
