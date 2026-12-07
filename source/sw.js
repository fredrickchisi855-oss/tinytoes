const CACHE_NAME="tinytoes-shell-v1";
const SHELL=["/","/manifest.webmanifest","/tinytoes-icon.svg"];
const DB_NAME="tinytoes-offline-queue";
const STORE_NAME="operations";
function openQueueDb(){
  return new Promise((resolve,reject)=>{
    const request=indexedDB.open(DB_NAME,1);
    request.onupgradeneeded=()=>{const db=request.result;if(!db.objectStoreNames.contains(STORE_NAME))db.createObjectStore(STORE_NAME,{keyPath:"op_id"})};
    request.onsuccess=()=>resolve(request.result);
    request.onerror=()=>reject(request.error);
  });
}
async function putOperations(items){
  if(!Array.isArray(items)||!items.length)return;
  const db=await openQueueDb();
  await new Promise((resolve,reject)=>{
    const tx=db.transaction(STORE_NAME,"readwrite"),store=tx.objectStore(STORE_NAME);
    items.forEach(item=>{if(item&&item.op_id)store.put(item)});
    tx.oncomplete=resolve;tx.onerror=()=>reject(tx.error);tx.onabort=()=>reject(tx.error);
  });
  db.close();
}
async function readOperations(){
  const db=await openQueueDb();
  const rows=await new Promise((resolve,reject)=>{
    const tx=db.transaction(STORE_NAME,"readonly"),req=tx.objectStore(STORE_NAME).getAll();
    req.onsuccess=()=>resolve(req.result||[]);req.onerror=()=>reject(req.error);
  });
  db.close();return rows.sort((a,b)=>String(a.client_updated_at||"").localeCompare(String(b.client_updated_at||"")));
}
async function removeOperations(ids){
  if(!ids.length)return;
  const db=await openQueueDb();
  await new Promise((resolve,reject)=>{
    const tx=db.transaction(STORE_NAME,"readwrite"),store=tx.objectStore(STORE_NAME);
    ids.forEach(id=>store.delete(id));
    tx.oncomplete=resolve;tx.onerror=()=>reject(tx.error);tx.onabort=()=>reject(tx.error);
  });
  db.close();
}
async function tellClients(ids){
  const clients=await self.clients.matchAll({type:"window",includeUncontrolled:true});
  clients.forEach(client=>client.postMessage({type:"SYNC_COMPLETE",op_ids:ids}));
}
async function runQueueSync(){
  let allDone=[];
  while(true){
    const pending=await readOperations();
    if(!pending.length)break;
    const batch=pending.slice(0,200);
    const response=await fetch("/api/sync/push",{method:"POST",credentials:"include",headers:{"Content-Type":"application/json"},body:JSON.stringify({operations:batch})});
    if(response.status===401)throw new Error("Sign-in required before offline sync");
    if(!response.ok)throw new Error("Offline sync request failed: "+response.status);
    const result=await response.json();
    const skipped=new Set((result.skipped||[]).map(item=>item.op_id));
    const done=batch.filter(item=>!skipped.has(item.op_id)).map(item=>item.op_id);
    await removeOperations(done);allDone=allDone.concat(done);
    if((result.skipped||[]).length)break;
    if(batch.length<pending.length)continue;
    if(!done.length)break;
  }
  if(allDone.length)await tellClients(allDone);
}
self.addEventListener("install",event=>{
  event.waitUntil(caches.open(CACHE_NAME).then(cache=>cache.addAll(SHELL)).then(()=>self.skipWaiting()));
});
self.addEventListener("activate",event=>{
  event.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(key=>key!==CACHE_NAME).map(key=>caches.delete(key)))).then(()=>self.clients.claim()));
});
self.addEventListener("message",event=>{
  const data=event.data||{};
  if(data.type==="QUEUE_OPERATIONS"){
    event.waitUntil(putOperations(data.operations||[]).then(()=>{
      if(self.registration.sync)return self.registration.sync.register("tinytoes-sync").catch(()=>{});
    }));
  }
});
self.addEventListener("sync",event=>{
  if(event.tag==="tinytoes-sync")event.waitUntil(runQueueSync());
});
self.addEventListener("fetch",event=>{
  const request=event.request,url=new URL(request.url);
  if(request.method!=="GET"||url.origin!==self.location.origin||url.pathname.startsWith("/api/"))return;
  if(request.mode==="navigate"){
    event.respondWith(fetch(request).then(response=>{
      if(response&&response.ok){const copy=response.clone();caches.open(CACHE_NAME).then(cache=>cache.put("/",copy))}
      return response;
    }).catch(async()=>await caches.match("/")||Response.error()));
    return;
  }
  event.respondWith(caches.match(request).then(cached=>cached||fetch(request).then(response=>{
    if(response&&response.ok){const copy=response.clone();caches.open(CACHE_NAME).then(cache=>cache.put(request,copy))}
    return response;
  })));
});
