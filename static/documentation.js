fetch('/documentation/rendered.html').then(response => {
  if (!response.ok) throw new Error('Не удалось загрузить README');
  return response.text();
}).then(html => {
  document.getElementById('readme').innerHTML = html;
}).catch(error => {
  document.getElementById('readme').textContent = error.message;
});
