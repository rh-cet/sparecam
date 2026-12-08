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
  devicesRef = null;
  uid = null;
  $('account').hidden = true;
  $('app-view').hidden = true;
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
  $('login-view').hidden = true;
  $('app-view').hidden = false;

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
    name.textContent = cam.name || 'Camera';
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
  call = new ViewerCall(cameraId, lens, showState, (stream) => {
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
  const wrap = $('video-wrap');
  if (document.fullscreenElement) document.exitFullscreen();
  else if (wrap.requestFullscreen) wrap.requestFullscreen();
  else if (wrap.webkitRequestFullscreen) wrap.webkitRequestFullscreen();
});

window.addEventListener('pagehide', stopCall);

// ---------- One live view ----------

function iceServers() {
  const servers = [{ urls: ['stun:stun.l.google.com:19302', 'stun:stun1.l.google.com:19302'] }];
  const turn = window.SPARECAM_TURN || {};
  const urls = (turn.urls || '').split(',').map((u) => u.trim()).filter(Boolean);
  if (urls.length) servers.push({ urls, username: turn.username, credential: turn.credential });
  return servers;
}

class ViewerCall {
  constructor(cameraId, lens, onState, onStream) {
    this.ref = db.ref(`users/${uid}/calls/${cameraId}`);
    this.lens = lens;
    this.onState = onState;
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
