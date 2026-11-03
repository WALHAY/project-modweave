async function updateStatus() {
  try {
    const response = await fetch('/status/data', { cache: 'no-store' });
    if (!response.ok) throw new Error(`Статус NGINX: HTTP ${response.status}`);
    const raw = await response.text();
    document.getElementById('raw').textContent = raw;
    document.getElementById('connections').textContent = raw.match(/Active connections:\s+(\d+)/)?.[1] || '—';
    document.getElementById('requests').textContent = raw.trim().split('\n')[2]?.trim().split(/\s+/)[2] || '—';
    const ready = await fetch('/ready', { cache: 'no-store' });
    const node = document.getElementById('readiness');
    node.textContent = ready.ok ? 'API готово обслуживать запросы' : `API недоступно (HTTP ${ready.status})`;
    node.className = ready.ok ? 'ok' : 'bad';
  } catch (error) {
    document.getElementById('raw').textContent = error.message;
  }
}
updateStatus();
setInterval(updateStatus, 5000);
