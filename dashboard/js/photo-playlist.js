// Date ordering and pairing are O(n log n); no all-pairs similarity scan.
export function makePlaylist(media, {aspect, favouritesOnly = false, seed = 'homehq'} = {}) {
  let pool = favouritesOnly ? media.filter(m => m.fav) : media.slice();
  if (!pool.length) pool = media.slice();
  const date = m => /^\d{4}-\d{2}-\d{2}$/.test(m.date || '') ? m.date : 'undated';
  const identity = m => String(m.id || m.filename || '');
  pool.sort((a,b) => date(a).localeCompare(date(b)) || identity(a).localeCompare(identity(b)));
  const portraits = pool.filter(m => aspect(m) < 1);
  const groups = new Map();
  const add = (items, layout) => {
    const key = date(items[0]);
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push({items, layout});
  };
  pool.filter(m => aspect(m) >= 1).forEach(m => {
    const ar = aspect(m);
    add([m], m.type === 'video' ? 'video' : ar >= 2.05 ? 'pano' : ar >= 1.45 ? 'wide' : ar >= 1.15 ? 'classic' : 'square');
  });
  for (let i = 0; i < portraits.length; i += 2) {
    const first = portraits[i];
    let second = portraits[i+1];
    if (!second && portraits.length > 1) second = portraits[0];
    // An older portrait may be reused, even when outside the favourites filter.
    if (!second) second = media.find(m => identity(m) !== identity(first) && aspect(m) < 1);
    if (second) add([first, second], 'diptych');
  }
  const hash = text => {
    let h = 2166136261;
    for (let i=0;i<text.length;i++) h = Math.imul(h ^ text.charCodeAt(i), 16777619);
    return h >>> 0;
  };
  // Stable for a session: metadata refreshes and swiping back never reshuffle it.
  return [...groups.keys()].sort((a,b) => hash(seed + a)-hash(seed+b) || a.localeCompare(b))
    .flatMap(key => groups.get(key));
}
