// ZpareCam web viewer for the Mac. Uses the same Firebase layout as the Android app:
//   users/<uid>/devices/<id>   cameras and their status
//   users/<uid>/calls/<id>     one live view (see app/src/main/java/app/sparecam/live/Signaling.kt)
'use strict';

const DOMAIN = 'camapp.local';
const $ = (id) => document.getElementById(id);

let auth, db, uid;
let devicesRef = null;
let cameras = {};
let selectedId = null;
let call = null;
let recordingsRef = null;
let driveRef = null;
let recordingSince = null;
let recTimer = null;
let tokenClient = null;
const DRIVE_SCOPE = 'https://www.googleapis.com/auth/drive.file';

// ---------- Start-up ----------

async function boot() {
  // Firebase Hosting serves this project's web config at this address.
  const res = await fetch('/__/firebase/init.json');
  if (!res.ok) {
    document.body.innerHTML = '<p style="padding:24px;font-family:sans-serif">This page must be opened from its Firebase Hosting address (see README, "Mac viewer").</p>';
    return;
  }
  firebase.initializeApp(await res.json());
  auth = firebase.auth();
  db = firebase.database();
  auth.onAuthStateChanged((user) => (user ? showApp(user) : showLogin()));
}

// ---------- Login ----------

function showLogin() {
  stopCall();
  if (devicesRef) devicesRef.off();
  if (recordingsRef) recordingsRef.off();
  if (driveRef) driveRef.off();
  devicesRef = recordingsRef = driveRef = null;
  uid = null;
  $('account').hidden = true;
  $('tabs').hidden = true;
  $('app-view').hidden = true;
  $('recordings-view').hidden = true;
  $('login-view').hidden = false;
  $('username').focus();
}

$('login-form').addEventListener('submit', async (e) => {
  e.preventDefault();
  const username = $('username').value.trim().toLowerCase();
  const password = $('password').value;
  const button = $('login-button');
  $('login-error').hidden = true;
  button.disabled = true;
  try {
    await auth.signInWithEmailAndPassword(`${username}@${DOMAIN}`, password);
  } catch (err) {
    const messages = {
      'auth/invalid-credential': "That username and password don't match.",
      'auth/wrong-password': "That username and password don't match.",
      'auth/invalid-login-credentials': "That username and password don't match.",
      'auth/user-not-found': "There's no account with that username. Create it in the Firebase console.",
      'auth/invalid-email': 'Usernames can use letters, numbers, dots and dashes.',
      'auth/too-many-requests': 'Too many tries. Wait a minute and try again.',
      'auth/network-request-failed': 'No internet connection.',
    };
    $('login-error').textContent = messages[err.code] || err.message;
    $('login-error').hidden = false;
  } finally {
    button.disabled = false;
  }
});

$('logout').addEventListener('click', () => {
  stopCall();
  auth.signOut();
});

// ---------- Camera list ----------

function showApp(user) {
  uid = user.uid;
  $('who').textContent = user.email.split('@')[0];
  $('account').hidden = false;
  $('tabs').hidden = false;
  $('login-view').hidden = true;
  showSection('cameras');

  recordingsRef = db.ref(`users/${uid}/recordings`);
  recordingsRef.on('value', (snap) => {
    const items = [];
    snap.forEach((child) => { items.push({ id: child.key, ...(child.val() || {}) }); });
    renderRecordings(items.sort((a, b) => (b.startedAt || 0) - (a.startedAt || 0)));
  });
  driveRef = db.ref(`users/${uid}/drive/connected`);
  driveRef.on('value', (snap) => {
    const connected = snap.val() === true;
    $('drive-status').textContent = connected ? 'Google Drive: connected' : 'Google Drive: not connected';
    $('drive-connect').textContent = connected ? 'Disconnect' : 'Connect Google Drive';
    $('drive-connect').dataset.connected = String(connected);
  });

  devicesRef = db.ref(`users/${uid}/devices`);
  devicesRef.on('value', (snap) => {
    cameras = {};
    snap.forEach((child) => {
      const d = child.val() || {};
      if (d.role === 'camera') cameras[child.key] = { id: child.key, ...d };
    });
    renderCameras();
    if (selectedId && cameras[selectedId]) renderLiveHeader(cameras[selectedId]);
  });
}

function statusInfo(status) {
  if (status === 'live') return { cls: 'live', word: 'Live' };
  if (status === 'standby') return { cls: 'standby', word: 'Standby' };
  return { cls: 'offline', word: 'Offline' };
}

function renderCameras() {
  const list = $('camera-list');
  list.innerHTML = '';
  const items = Object.values(cameras).sort((a, b) => (a.name || '').localeCompare(b.name || ''));
  $('no-cameras').hidden = items.length > 0;
  for (const cam of items) {
    const s = statusInfo(cam.status);
    const li = document.createElement('li');
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'camera';
    btn.disabled = s.cls === 'offline' && cam.id !== selectedId;
    if (cam.id === selectedId) btn.setAttribute('aria-current', 'true');

    const info = document.createElement('span');
    info.className = 'info';
    const name = document.createElement('span');
    name.className = 'name';
    const nameText = document.createElement('span');
    nameText.className = 'name-text';
    nameText.textContent = cam.name || 'Camera';
    name.append(nameText);
    if (s.cls !== 'offline' && cam.health) name.append(healthIcons(cam.health));
    const model = document.createElement('span');
    model.className = 'model';
    model.textContent = cam.model || '';
    const status = document.createElement('span');
    status.className = `status ${s.cls}`;
    const dot = document.createElement('span');
    dot.className = 'dot';
    status.append(dot, document.createTextNode(s.cls === 'standby' ? 'Standby · click to wake' : s.word));
    info.append(name, model, status);
    btn.append(info);
    btn.addEventListener('click', () => openCamera(cam.id));
    li.append(btn);
    list.append(li);
  }
}


// Battery, network and camera/mic use, next to each camera's name.
const ICONS = {
  battery: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><rect x="2" y="7" width="17" height="10" rx="2"/><path d="M22 11v2"/></svg>',
  wifi: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0M2 9a15 15 0 0 1 20 0"/><circle cx="12" cy="19.5" r="1"/></svg>',
  mobile: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M4 20v-3M9 20v-7M14 20V9M19 20V4"/></svg>',
  none: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M2 2l20 20M8.5 16a5 5 0 0 1 7 0"/><circle cx="12" cy="19.5" r="1"/></svg>',
  camera: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" aria-hidden="true"><path d="M23 7l-7 5 7 5V7z"/><rect x="1" y="5" width="15" height="14" rx="2"/></svg>',
  mic: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><rect x="9" y="2" width="6" height="12" rx="3"/><path d="M5 10a7 7 0 0 0 14 0M12 17v5"/></svg>',
};

function healthIcons(h) {
  const box = document.createElement('span');
  box.className = 'health';
  const add = (svg, label, cls, text) => {
    const el = document.createElement('span');
    el.className = `h-item ${cls || ''}`;
    el.title = label;
    el.setAttribute('aria-label', label);
    el.innerHTML = svg;
    if (text) el.append(document.createTextNode(text));
    box.append(el);
  };
  if (typeof h.battery === 'number') {
    const low = h.battery <= 15 && !h.charging;
    add(ICONS.battery, `Battery ${h.battery}%${h.charging ? ', charging' : ''}`, low ? 'h-low' : '', `${h.battery}%${h.charging ? '+' : ''}`);
  }
  if (h.network === 'wifi') add(ICONS.wifi, 'On Wi-Fi');
  else if (h.network === 'mobile') add(ICONS.mobile, 'On mobile data');
  else add(ICONS.none, 'No network', 'h-low');
  if (h.camera) add(ICONS.camera, 'Camera in use', 'h-on');
  if (h.mic) add(ICONS.mic, 'Microphone in use', 'h-on');
  return box;
}

// ---------- Live view ----------

function renderLiveHeader(cam) {
  $('live-name').textContent = cam.name || 'Camera';
  $('live-model').textContent = cam.model || '';
}

function renderLenses(cam, current) {
  const box = $('lenses');
  box.innerHTML = '';
  const lenses = cam.lenses || {};
  const options = [];
  if (lenses.front !== false) options.push(['front', 'Front']);
  options.push(['back', 'Back']);
  if (lenses.wide === true) options.push(['wide', 'Wide']);
  for (const [value, label] of options) {
    const b = document.createElement('button');
    b.type = 'button';
    b.setAttribute('role', 'radio');
    b.setAttribute('aria-checked', String(value === current));
    b.textContent = label;
    b.addEventListener('click', () => {
      if (call) call.setLens(value);
      for (const other of box.children) other.setAttribute('aria-checked', String(other === b));
    });
    box.append(b);
  }
}

function openCamera(cameraId) {
  const cam = cameras[cameraId];
  if (!cam) return;
  stopCall();
  selectedId = cameraId;
  renderCameras();
  $('empty-stage').hidden = true;
  $('live').hidden = false;
  renderLiveHeader(cam);
  renderLenses(cam, 'back');
  startCall(cameraId, 'back');
}

function startCall(cameraId, lens) {
  const video = $('video');
  video.srcObject = null;
  video.muted = false;
  setMuteUi(false);
  setRecordingUi(null);
  call = new ViewerCall(cameraId, lens, showState, setRecordingUi, (stream) => {
    video.srcObject = stream;
    video.play().catch(() => {
      // The browser blocked sound until the page is clicked.
      video.muted = true;
      video.play().catch(() => {});
      $('unmute').hidden = false;
    });
  });
  call.start();
}

function stopCall() {
  if (call) call.close();
  call = null;
  $('live-badge').hidden = true;
  setRecordingUi(null);
}

function showState(state) {
  const texts = {
    waking: 'Waking the camera…',
    connecting: 'Connecting…',
    reconnecting: 'Connection dropped. Reconnecting…',
    noAnswer: "The camera didn't answer. Check it's in standby and online.",
    takenOver: 'This camera was opened on another device.',
    failed: "Couldn't connect. If a phone is on mobile data, the relay in the README may be needed.",
    ended: 'Live view ended.',
  };
  const live = state === 'live';
  $('live-badge').hidden = !live;
  $('record').disabled = !live;
  $('overlay').hidden = live && $('unmute').hidden;
  $('overlay').classList.toggle('transparent', live);
  $('overlay-text').textContent = live ? '' : texts[state] || '';
  $('spinner').hidden = !['waking', 'connecting', 'reconnecting'].includes(state);
  $('retry').hidden = !['noAnswer', 'takenOver', 'failed', 'ended'].includes(state);
}

$('retry').addEventListener('click', () => {
  if (selectedId) openCamera(selectedId);
});

$('unmute').addEventListener('click', () => {
  const video = $('video');
  video.muted = false;
  video.play().catch(() => {});
  $('unmute').hidden = true;
  setMuteUi(false);
  $('overlay').hidden = true;
});

function setMuteUi(muted) {
  $('mute-label').textContent = muted ? 'Sound off' : 'Sound on';
  $('mute').setAttribute('aria-label', muted ? 'Turn sound on' : 'Turn sound off');
}

$('mute').addEventListener('click', () => {
  const video = $('video');
  video.muted = !video.muted;
  setMuteUi(video.muted);
});

$('fullscreen').addEventListener('click', () => {
  // The whole live section goes full screen, so lens, record and sound stay reachable.
  const wrap = $('live');
  if (document.fullscreenElement) document.exitFullscreen();
  else if (wrap.requestFullscreen) wrap.requestFullscreen();
  else if (wrap.webkitRequestFullscreen) wrap.webkitRequestFullscreen();
});

window.addEventListener('pagehide', stopCall);


// ---------- Sections ----------

function showSection(name) {
  const cams = name === 'cameras';
  $('app-view').hidden = !cams;
  $('recordings-view').hidden = cams;
  $('tab-cameras').toggleAttribute('aria-current', cams);
  $('tab-recordings').toggleAttribute('aria-current', !cams);
  if (cams) $('tab-cameras').setAttribute('aria-current', 'page');
  else $('tab-recordings').setAttribute('aria-current', 'page');
}
$('tab-cameras').addEventListener('click', () => showSection('cameras'));
$('tab-recordings').addEventListener('click', () => showSection('recordings'));

// ---------- Google Drive ----------

// Asks Google for permission to save files the app creates. Must start from a click.
function driveToken() {
  return new Promise((resolve, reject) => {
    const clientId = window.ZPARECAM_GOOGLE_CLIENT_ID;
    if (!clientId) return reject(new Error('Recording isn\'t set up yet: the Google client id is missing (README, "Recording").'));
    if (!window.google || !google.accounts || !google.accounts.oauth2) {
      return reject(new Error("Google sign-in didn't load. Reload the page and try again."));
    }
    if (!tokenClient) {
      tokenClient = google.accounts.oauth2.initTokenClient({ client_id: clientId, scope: DRIVE_SCOPE, callback: () => {} });
    }
    tokenClient.callback = (resp) => (resp.error ? reject(new Error(resp.error)) : resolve(resp.access_token));
    tokenClient.error_callback = (err) => reject(new Error(err && (err.message || err.type) || 'Google sign-in was closed.'));
    tokenClient.requestAccessToken({ prompt: '' });
  });
}

// The camera phone uses this short-lived token to upload the recording.
function saveToken(token) {
  return db.ref(`users/${uid}/drive`).set({
    accessToken: token,
    expiresAt: Date.now() + 55 * 60 * 1000,
    connected: true,
    updatedAt: firebase.database.ServerValue.TIMESTAMP,
  });
}

$('drive-connect').addEventListener('click', () => {
  if ($('drive-connect').dataset.connected === 'true') {
    db.ref(`users/${uid}/drive`).remove();
    return;
  }
  driveToken().then(saveToken).catch((err) => {
    $('drive-status').textContent = err.message;
  });
});

// ---------- Recording ----------

function pad(n) { return String(n).padStart(2, '0'); }
function elapsed(ms) {
  const t = Math.max(0, Math.floor(ms / 1000));
  const h = Math.floor(t / 3600), m = Math.floor((t % 3600) / 60), s = t % 60;
  return h ? `${h}:${pad(m)}:${pad(s)}` : `${pad(m)}:${pad(s)}`;
}

function setRecordingUi(since) {
  recordingSince = since;
  clearInterval(recTimer);
  const on = since != null;
  $('rec-badge').hidden = !on;
  $('record').classList.toggle('on', on);
  $('record-label').textContent = on ? 'Stop recording' : 'Record';
  if (on) {
    const tick = () => { $('rec-time').textContent = 'REC ' + elapsed(Date.now() - since); };
    tick();
    recTimer = setInterval(tick, 1000);
  }
}

$('record').addEventListener('click', () => {
  $('record-error').hidden = true;
  if (!call) return;
  if (recordingSince != null) {
    call.setRecording(false);
    return;
  }
  const current = call;
  $('record').disabled = true;
  $('record-label').textContent = 'Starting…';
  driveToken()
    .then(saveToken)
    .then(() => {
      current.setRecording(true);
      setTimeout(() => {
        if (call === current && recordingSince == null) {
          $('record-label').textContent = 'Record';
          $('record-error').textContent = "The camera didn't start recording. Try again.";
          $('record-error').hidden = false;
        }
      }, 10000);
    })
    .catch((err) => {
      $('record-label').textContent = 'Record';
      $('record-error').textContent = err.message;
      $('record-error').hidden = false;
    })
    .finally(() => { $('record').disabled = !(call && call.pc && call.pc.connectionState === 'connected'); });
});

// ---------- Recordings list ----------

function renderRecordings(items) {
  const body = $('recordings-body');
  body.innerHTML = '';
  $('no-recordings').hidden = items.length > 0;
  const statusText = {
    saved: ['Saved to Drive', 's-saved'],
    waiting: ['Waiting for Drive access (press Record or Connect again)', 's-waiting'],
    failed: ['Upload failed, will retry', 's-failed'],
    uploading: ['Uploading from the camera…', 's-uploading'],
  };
  for (const r of items) {
    const tr = document.createElement('tr');
    const cells = [
      r.cameraName || 'Camera',
      r.startedAt ? new Date(r.startedAt).toLocaleString(undefined, { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) : '',
      elapsed(r.durationMs || 0),
      r.sizeBytes ? `${(r.sizeBytes / 1048576).toFixed(1)} MB` : '',
    ];
    for (const text of cells) {
      const td = document.createElement('td');
      td.textContent = text;
      tr.append(td);
    }
    const [label, cls] = statusText[r.status] || statusText.uploading;
    const st = document.createElement('td');
    st.textContent = label;
    st.className = cls;
    tr.append(st);
    const open = document.createElement('td');
    if (r.status === 'saved' && r.link) {
      const a = document.createElement('a');
      a.href = r.link;
      a.target = '_blank';
      a.rel = 'noopener';
      a.textContent = 'Open in Drive';
      open.append(a);
    }
    tr.append(open);
    body.append(tr);
  }
}

// ---------- One live view ----------

function iceServers() {
  const servers = [{ urls: ['stun:stun.l.google.com:19302', 'stun:stun1.l.google.com:19302'] }];
  const turn = window.SPARECAM_TURN || {};
  const urls = (turn.urls || '').split(',').map((u) => u.trim()).filter(Boolean);
  if (urls.length) servers.push({ urls, username: turn.username, credential: turn.credential });
  return servers;
}

class ViewerCall {
  constructor(cameraId, lens, onState, onRecording, onStream) {
    this.ref = db.ref(`users/${uid}/calls/${cameraId}`);
    this.lens = lens;
    this.onState = onState;
    this.onRecording = onRecording;
    this.onStream = onStream;
    this.sessionId = crypto.randomUUID();
    this.written = false;
    this.answerSeen = false;
    this.remoteSet = false;
    this.pendingLocal = [];
    this.pendingRemote = [];
    this.closed = false;
    this.timer = null;
    this.stream = new MediaStream();
  }

  async start() {
    this.onState('waking');
    try {
      const pc = new RTCPeerConnection({ iceServers: iceServers() });
      this.pc = pc;
      pc.addTransceiver('video', { direction: 'recvonly' });
      pc.addTransceiver('audio', { direction: 'recvonly' });

      pc.ontrack = (e) => {
        this.stream.addTrack(e.track);
        this.onStream(this.stream);
      };
      pc.onicecandidate = (e) => {
        if (!e.candidate) return;
        const c = { candidate: e.candidate.candidate, sdpMid: e.candidate.sdpMid, sdpMLineIndex: e.candidate.sdpMLineIndex };
        if (this.written) this.ref.child('viewerIce').push(c);
        else this.pendingLocal.push(c);
      };
      pc.onconnectionstatechange = () => {
        const s = pc.connectionState;
        if (s === 'connected') {
          clearTimeout(this.timer);
          this.onState('live');
        } else if (s === 'disconnected') {
          this.onState('reconnecting');
          clearTimeout(this.timer);
          this.timer = setTimeout(() => this.fail('failed'), 20000);
        } else if (s === 'failed') {
          this.fail('failed');
        }
      };

      const offer = await pc.createOffer();
      await pc.setLocalDescription(offer);

      // If this tab disappears, Firebase removes the request and the camera sleeps again.
      this.ref.onDisconnect().remove();
      await this.ref.set({
        sessionId: this.sessionId,
        viewer: 'web',
        offer: { type: offer.type, sdp: offer.sdp },
        lens: this.lens,
        startedAt: firebase.database.ServerValue.TIMESTAMP,
      });
      this.written = true;
      this.pendingLocal.forEach((c) => this.ref.child('viewerIce').push(c));
      this.pendingLocal = [];

      this.answerHandler = this.ref.child('answer').on('value', (snap) => this.onAnswer(snap.val()));
      this.iceHandler = this.ref.child('cameraIce').on('child_added', (snap) => this.onCameraIce(snap.val()));
      this.recHandler = this.ref.child('recordingState').on('value', (snap) => {
        const r = snap.val();
        this.onRecording(r && r.state === 'recording' ? r.startedAt || Date.now() : null);
      });
      this.sessionHandler = this.ref.child('sessionId').on('value', (snap) => {
        const current = snap.val();
        if (current && current !== this.sessionId) this.fail('takenOver', false);
      });

      this.timer = setTimeout(() => {
        if (!this.answerSeen) this.fail('noAnswer');
      }, 25000);
    } catch (err) {
      console.warn('Live view failed to start', err);
      this.fail('failed');
    }
  }

  async onAnswer(answer) {
    if (!answer || this.answerSeen || this.closed) return;
    this.answerSeen = true;
    this.onState('connecting');
    try {
      await this.pc.setRemoteDescription({ type: answer.type, sdp: answer.sdp });
      this.remoteSet = true;
      for (const c of this.pendingRemote) await this.pc.addIceCandidate(c).catch(() => {});
      this.pendingRemote = [];
      clearTimeout(this.timer);
      this.timer = setTimeout(() => {
        if (this.pc && this.pc.connectionState !== 'connected') this.fail('failed');
      }, 30000);
    } catch (err) {
      console.warn("Couldn't use the camera's answer", err);
      this.fail('failed');
    }
  }

  onCameraIce(c) {
    if (!c || !c.candidate || this.closed) return;
    const ice = { candidate: c.candidate, sdpMid: c.sdpMid || null, sdpMLineIndex: c.sdpMLineIndex ?? 0 };
    if (this.remoteSet) this.pc.addIceCandidate(ice).catch(() => {});
    else this.pendingRemote.push(ice);
  }

  setRecording(on) {
    if (!this.closed) this.ref.child('record').set(on);
  }

  setLens(lens) {
    this.lens = lens;
    if (!this.closed) this.ref.child('lens').set(lens);
  }

  fail(state, removeRequest = true) {
    if (this.closed) return;
    this.release(removeRequest);
    this.onState(state);
  }

  close() {
    if (this.closed) return;
    this.release(true);
  }

  release(removeRequest) {
    this.closed = true;
    clearTimeout(this.timer);
    this.ref.child('answer').off('value', this.answerHandler);
    this.ref.child('cameraIce').off('child_added', this.iceHandler);
    this.ref.child('sessionId').off('value', this.sessionHandler);
    this.ref.child('recordingState').off('value', this.recHandler);
    this.ref.onDisconnect().cancel();
    if (removeRequest) {
      // Only remove the request if it is still ours.
      this.ref.child('sessionId').once('value').then((snap) => {
        if (snap.val() === this.sessionId) this.ref.remove();
      });
    }
    if (this.pc) this.pc.close();
    this.pc = null;
  }
}

boot();
