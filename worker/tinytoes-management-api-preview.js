import { DurableObject } from "cloudflare:workers";
const allowedOrigin=o=>o==="https://tinytoes-1sn.pages.dev"||(o.startsWith("https://")&&o.endsWith(".tinytoes-1sn.pages.dev"));
const json=(d,s=200,h={})=>new Response(JSON.stringify(d),{status:s,headers:{"Content-Type":"application/json; charset=utf-8",...h}});
const b64=b=>btoa(String.fromCharCode(...new Uint8Array(b))).replace(/\+/g,"-").replace(/\//g,"_").replace(/=+$/,"");
const un64=s=>Uint8Array.from(atob(s.replace(/-/g,"+").replace(/_/g,"/")),c=>c.charCodeAt(0));
const hex=b=>Array.from(new Uint8Array(b),x=>x.toString(16).padStart(2,"0")).join("");
async function sha(s){return hex(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(s)))}
async function hashPass(p,salt=crypto.getRandomValues(new Uint8Array(16))){const k=await crypto.subtle.importKey("raw",new TextEncoder().encode(p),"PBKDF2",false,["deriveBits"]);return b64(salt)+"."+b64(await crypto.subtle.deriveBits({name:"PBKDF2",salt,iterations:100000,hash:"SHA-256"},k,256))}
async function checkPass(p,stored){const a=String(stored||"").split(".");return a.length===2&&(await hashPass(p,un64(a[0]))).split(".")[1]===a[1]}
function cookie(req){const p=(req.headers.get("Cookie")||"").split(";").map(x=>x.trim()).find(x=>x.startsWith("tt_session="));return p?decodeURIComponent(p.slice(11)):""}
const setCookie=(v,age=604800)=>"tt_session="+encodeURIComponent(v)+"; Path=/; HttpOnly; Secure; SameSite=None; Max-Age="+age;
async function userFor(req,env){const t=cookie(req);if(!t)return null;return await env.DB.prepare("SELECT u.id,u.full_name,u.username,u.email,COALESCE(u.app_role,u.role) AS role,u.branch_id,u.learner_id,u.active FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.token_hash=? AND s.expires_at>? AND u.active=1").bind(await sha(t),new Date().toISOString()).first()}
async function audit(env,u,b,a,t,id,d={}){await env.DB.prepare("INSERT INTO audit_logs (id,user_id,branch_id,action,entity_type,entity_id,details_json,created_at) VALUES (?,?,?,?,?,?,?,?)").bind(crypto.randomUUID(),u?.id||null,b||null,a,t||null,id||null,JSON.stringify(d),new Date().toISOString()).run()}

async function submitVoidRequest(env,u,branchId,receiptId,reason,requestId){
 const existing=await env.DB.prepare("SELECT id,status,auto_approved,harare_day,amount_minor,cashier_id FROM receipt_void_requests WHERE id=?").bind(requestId).first();
 if(existing){if(existing.cashier_id!==u.id)return {error:"Request ID is already in use",status:409};return {ok:true,request:existing,duplicate:true}}
 if(u.role!=="cashier")return {error:"Only a cashier can submit a receipt void request",status:403};
 if(!reason||String(reason).trim().length<3)return {error:"A clear reason of at least 3 characters is required",status:400};
 if(String(branchId)!==String(u.branch_id||""))return {error:"You can only void receipts in your assigned branch",status:403};
 const receipt=await env.DB.prepare("SELECT branch_id,data_json,deleted_at FROM app_records WHERE entity_type='receipt' AND record_id=?").bind(receiptId).first();
 if(!receipt||receipt.deleted_at)return {error:"Receipt was not found on the server",status:404};
 if(receipt.branch_id!==branchId)return {error:"Receipt belongs to another branch",status:403};
 const rd=JSON.parse(receipt.data_json||"{}");
 if(rd.status==="Voided"||rd.status==="Void Requested")return {error:"This receipt already has a void decision or pending request",status:409};
 const amount=Math.round(Number(rd.totalCents||rd.amount_minor||0));
 if(!Number.isFinite(amount)||amount<=0)return {error:"Receipt amount is invalid",status:400};
 const day=new Date(Date.now()+7200000).toISOString().slice(0,10),now=new Date().toISOString();
 await env.DB.prepare("INSERT OR IGNORE INTO cashier_void_daily (cashier_id,harare_day,first_request_id,created_at) VALUES (?,?,?,?)").bind(u.id,day,requestId,now).run();
 const quota=await env.DB.prepare("SELECT first_request_id FROM cashier_void_daily WHERE cashier_id=? AND harare_day=?").bind(u.id,day).first();
 const setting=await env.DB.prepare("SELECT auto_limit_minor FROM void_settings WHERE id=1").first();
 const autoApproved=!!(quota&&quota.first_request_id===requestId&&(setting?.auto_limit_minor==null||amount<=Number(setting.auto_limit_minor)));
 const status=autoApproved?"approved":"pending";
 await env.DB.prepare("INSERT OR IGNORE INTO receipt_void_requests (id,receipt_id,branch_id,cashier_id,harare_day,amount_minor,reason,status,auto_approved,created_at,decided_at) VALUES (?,?,?,?,?,?,?,?,?,?,?)").bind(requestId,receiptId,branchId,u.id,day,amount,String(reason).trim().slice(0,500),status,autoApproved?1:0,now,autoApproved?now:null).run();
 const newData={...rd,status:autoApproved?"Voided":"Void Requested",voidReason:String(reason).trim().slice(0,500),voidRequestId:requestId};
 await env.DB.prepare("UPDATE app_records SET data_json=?,revision=revision+1,updated_at=?,updated_by=? WHERE entity_type='receipt' AND record_id=?").bind(JSON.stringify(newData),now,u.id,receiptId).run();
 if(autoApproved)await env.DB.prepare("UPDATE receipts SET voided_at=?,voided_by=?,void_reason=? WHERE id=? AND branch_id=?").bind(now,u.id,String(reason).trim().slice(0,500),receiptId,branchId).run();
 await audit(env,u,branchId,autoApproved?"receipt.void_auto_approved":"receipt.void_requested","receipt",receiptId,{request_id:requestId,amount_minor:amount,harare_day:day,reason:String(reason).trim(),auto_approved:autoApproved});
 try{await dispatchRolePush(env,branchId,["accountant"],u.id,{title:autoApproved?"Receipt void auto-approved":"Receipt void request",body:autoApproved?"A cashier receipt void was auto-approved under the configured limit.":"A cashier submitted a receipt void request for review.",route:"receipts"})}catch(e){}
 return {ok:true,request:{id:requestId,receipt_id:receiptId,branch_id:branchId,cashier_id:u.id,harare_day:day,amount_minor:amount,reason:String(reason).trim(),status,auto_approved:autoApproved?1:0,created_at:now},receipt:newData};
}
async function decideVoidRequest(env,u,requestId,approved,decisionReason){
 if(!["owner","administrator","branch_manager"].includes(u.role))return {error:"Only an Owner, Administrator or Branch Manager can decide a pending void",status:403};
 const row=await env.DB.prepare("SELECT * FROM receipt_void_requests WHERE id=?").bind(requestId).first();
 if(!row)return {error:"Void request not found",status:404};
 if(u.role==="branch_manager"&&row.branch_id!==u.branch_id)return {error:"You can only decide requests for your assigned branch",status:403};
 if(row.status!=="pending")return {error:"This void request has already been decided",status:409};
 const now=new Date().toISOString(),status=approved?"approved":"rejected";
 const result=await env.DB.prepare("UPDATE receipt_void_requests SET status=?,decided_by=?,decision_reason=?,decided_at=? WHERE id=? AND status='pending'").bind(status,u.id,String(decisionReason||"").trim().slice(0,500)||null,now,requestId).run();
 if(Number(result.meta?.changes||0)!==1)return {error:"Another authorised user has already decided this request",status:409};
 const rec=await env.DB.prepare("SELECT data_json FROM app_records WHERE entity_type='receipt' AND record_id=?").bind(row.receipt_id).first();
 if(rec){const data=JSON.parse(rec.data_json||"{}"),updated={...data,status:approved?"Voided":"Issued",voidReason:approved?row.reason:"",voidRequestId:requestId,voidDecisionReason:String(decisionReason||"").trim()};await env.DB.prepare("UPDATE app_records SET data_json=?,revision=revision+1,updated_at=?,updated_by=? WHERE entity_type='receipt' AND record_id=?").bind(JSON.stringify(updated),now,u.id,row.receipt_id).run()}
 if(approved)await env.DB.prepare("UPDATE receipts SET voided_at=?,voided_by=?,void_reason=? WHERE id=?").bind(now,u.id,row.reason,row.receipt_id).run();
 await audit(env,u,row.branch_id,approved?"receipt.void_approved":"receipt.void_rejected","receipt",row.receipt_id,{request_id:requestId,cashier_id:row.cashier_id,decision_reason:decisionReason||""});
 try{await dispatchRolePush(env,row.branch_id,["cashier"],u.id,{title:approved?"Receipt void approved":"Receipt void rejected",body:approved?"A receipt void request has been approved.":"A receipt void request has been reviewed. Check the receipt record.",route:"receipts",targetUserId:row.cashier_id})}catch(e){}
 return {ok:true,request:{...row,status,decided_by:u.id,decision_reason:decisionReason||null,decided_at:now}};
}


export class TinyToesRealtimeRoom extends DurableObject {
 async fetch(request) {
  if(request.headers.get("Upgrade")!=="websocket")return new Response("WebSocket upgrade required",{status:426});
  const pair=new WebSocketPair(),client=pair[0],server=pair[1];
  this.ctx.acceptWebSocket(server);
  server.serializeAttachment({userId:request.headers.get("X-TT-User")||"",role:request.headers.get("X-TT-Role")||"",connectedAt:Date.now()});
  return new Response(null,{status:101,webSocket:client});
 }
 async broadcast(event) {
  const message=JSON.stringify(event);let delivered=0;
  for(const socket of this.ctx.getWebSockets()){try{socket.send(message);delivered++}catch(error){}}
  return delivered;
 }
 webSocketClose(socket,code,reason) {
  try { if(code>=1000&&code<5000&&![1004,1005,1006,1015].includes(code))socket.close(code,reason);else socket.close(); } catch(error) {}
 }
}


async function firebaseAccessToken(env){
 const raw=env.FIREBASE_SERVICE_ACCOUNT_JSON;if(!raw)throw new Error("Firebase service account is not configured");
 const account=JSON.parse(raw);if(!account.client_email||!account.private_key||!account.project_id)throw new Error("Firebase service account is incomplete");
 const now=Math.floor(Date.now()/1000),enc=o=>b64(new TextEncoder().encode(JSON.stringify(o)));
 const unsigned=enc({alg:"RS256",typ:"JWT"})+"."+enc({iss:account.client_email,sub:account.client_email,aud:"https://oauth2.googleapis.com/token",iat:now,exp:now+3600,scope:"https://www.googleapis.com/auth/firebase.messaging"});
 const pem=account.private_key.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\\s/g,""),der=Uint8Array.from(atob(pem),c=>c.charCodeAt(0));
 const key=await crypto.subtle.importKey("pkcs8",der,{name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"},false,["sign"]),sig=await crypto.subtle.sign("RSASSA-PKCS1-v1_5",key,new TextEncoder().encode(unsigned));
 const response=await fetch("https://oauth2.googleapis.com/token",{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded"},body:new URLSearchParams({grant_type:"urn:ietf:params:oauth:grant-type:jwt-bearer",assertion:unsigned+"."+b64(sig)})}),data=await response.json();
 if(!response.ok||!data.access_token)throw new Error("Firebase OAuth token exchange failed");return {accessToken:data.access_token,projectId:account.project_id};
}
async function sendFirebaseMessage(env,token,payload){
 const auth=await firebaseAccessToken(env),response=await fetch("https://fcm.googleapis.com/v1/projects/"+encodeURIComponent(auth.projectId)+"/messages:send",{method:"POST",headers:{Authorization:"Bearer "+auth.accessToken,"Content-Type":"application/json"},body:JSON.stringify({message:{token,data:Object.fromEntries(Object.entries(payload||{}).map(([k,v])=>[k,String(v)])),android:{priority:"HIGH",notification:{title:String(payload.title||"Tiny Toes"),body:String(payload.body||""),channel_id:"tinytoes_school_alerts",sound:"default",default_vibrate_timings:true}},webpush:{headers:{Urgency:"high"}}}})});
 const result=await response.json().catch(()=>({}));return {ok:response.ok,status:response.status,result};
}



async function dispatchUserPush(env,targetUserId,actorId,payload){
 if(!targetUserId||targetUserId===actorId)return;
 const rows=await env.DB.prepare("SELECT id,token FROM push_devices WHERE user_id=? AND user_id<>?").bind(targetUserId,actorId||"").all();
 for(const row of rows.results||[]){
  try{
   const sent=await sendFirebaseMessage(env,row.token,{title:payload.title,body:payload.body,route:payload.route||"alerts",url:"./",eventId:crypto.randomUUID()});
   const code=String(sent.result?.error?.details?.[0]?.errorCode||sent.result?.error?.status||"");
   if(!sent.ok&&(sent.status===404||code==="UNREGISTERED"||code==="NOT_FOUND"))await env.DB.prepare("DELETE FROM push_devices WHERE id=?").bind(row.id).run();
  }catch(error){console.error("TinyToes targeted push failed",error?.message||String(error))}
 }
}
async function dispatchSyncedEventPush(env,u,type,branchId,data,recordId){
 const learnerId=String(data.learnerId||data.learner_id||"");
 if(type==="reception_record"||type==="learner"){
  const title=type==="learner"?"New learner registration":"New reception activity";
  const body=type==="learner"?"A receptionist registered a learner.":"A receptionist recorded an activity that may need review.";
  await dispatchRolePush(env,branchId,["branch_manager"],u.id,{title,body,route:"reception"});
  return;
 }
 if(type==="parent_message"){
  if(u.role==="parent"){
   await dispatchRolePush(env,branchId,["teacher","branch_manager"],u.id,{title:"New parent message",body:"A parent sent a message to the school. Please review the conversation.",route:"parent_messages"});
  }else{
   if(!learnerId)return;
   const parents=await env.DB.prepare("SELECT id FROM users WHERE learner_id=? AND role='parent' AND active=1").bind(learnerId).all();
   for(const parent of parents.results||[])await dispatchUserPush(env,parent.id,u.id,{title:"New school message",body:"The school has sent a message about your child's school account.",route:"parent_messages"});
  }
  return;
 }
 if(["attendance","care_log","notice","receipt"].includes(type)&&learnerId){
  const titles={attendance:"Attendance update",care_log:"Learner care update",notice:"New school notice",receipt:"Payment receipt update"};
  const bodies={attendance:"Your child's attendance record has been updated.",care_log:"There is a new care update for your child.",notice:"The school has shared a notice for your child's branch.",receipt:"A payment receipt has been recorded for your child's account."};
  const parents=await env.DB.prepare("SELECT id FROM users WHERE learner_id=? AND role='parent' AND active=1").bind(learnerId).all();
  for(const parent of parents.results||[])await dispatchUserPush(env,parent.id,u.id,{title:titles[type],body:bodies[type],route:type==="receipt"?"receipts":type==="notice"?"alerts":"learners"});
 }
}

async function dispatchAdminActivityPush(env,u,path,result){
 if(!u||!u.id||["owner","administrator"].includes(u.role))return;
 if(result&&result.ok===false)return;
 if(result&&typeof result.accepted==="number"&&result.accepted<1)return;
 const modules=[
  ["/api/pickup-qr","pickup authorisations"],["/api/learners","learner records"],["/api/attendance","attendance"],["/api/care","learner care"],["/api/receipts","payments and receipts"],["/api/void-requests","receipt void requests"],["/api/expenses","expenses"],["/api/transport","transport"],["/api/parent","parent communication"],["/api/reception","reception"],["/api/notifications","notifications"],["/api/settings","school settings"],["/api/users","user accounts"],["/api/branches","branches"],["/api/sync/push","school records"]
 ];
 let area="school management";
 for(const [prefix,label] of modules)if(path.startsWith(prefix)){area=label;break}
 const branch=u.branch_id?await env.DB.prepare("SELECT name FROM branches WHERE id=?").bind(u.branch_id).first():null;
 const actorName=String(u.full_name||u.username||"A user").slice(0,70);
 const role=String(u.role||"staff").replace(/_/g," ");
 const branchText=branch?.name?" at "+String(branch.name).slice(0,50):"";
 const body=(actorName+" ("+role+") completed an action in "+area+branchText+".").slice(0,180);
 const rows=await env.DB.prepare("SELECT id,token FROM push_devices WHERE user_id<>? AND role IN ('owner','administrator')").bind(u.id).all();
 for(const row of rows.results||[]){
  try{
   const sent=await sendFirebaseMessage(env,row.token,{title:"TinyToes user activity",body,route:"alerts",url:"./",eventId:crypto.randomUUID()});
   const code=String(sent.result?.error?.details?.[0]?.errorCode||sent.result?.error?.status||"");
   if(!sent.ok&&(sent.status===404||code==="UNREGISTERED"||code==="NOT_FOUND"))await env.DB.prepare("DELETE FROM push_devices WHERE id=?").bind(row.id).run();
  }catch(error){console.error("Admin activity push delivery failed",error?.message||String(error))}
 }
}

async function dispatchRolePush(env,branchId,roles,actorId,payload){
 const wanted=[...new Set((roles||[]).filter(Boolean))],placeholders=wanted.map(()=>"?").join(",");
 if(!wanted.length||!branchId)return;
 const targetUserId=payload.targetUserId||null;const rows=await env.DB.prepare("SELECT id,token FROM push_devices WHERE user_id<>? AND branch_id=? AND role IN ("+placeholders+") AND (? IS NULL OR user_id=?)").bind(actorId||"",branchId,...wanted,targetUserId,targetUserId).all();
 for(const row of rows.results||[]){
  try{
   const sent=await sendFirebaseMessage(env,row.token,{title:payload.title,body:payload.body,route:payload.route||"alerts",url:"./",eventId:crypto.randomUUID()});
   const code=String(sent.result?.error?.details?.[0]?.errorCode||sent.result?.error?.status||"");
   if(!sent.ok&&(sent.status===404||code==="UNREGISTERED"||code==="NOT_FOUND"))await env.DB.prepare("DELETE FROM push_devices WHERE id=?").bind(row.id).run();
  }catch(error){console.error("TinyToes push delivery failed",error?.message||String(error))}
 }
}


async function buildBranchPerformanceReport(env) {
 const harareNow=new Date(Date.now()+7200000),to=harareNow.toISOString().slice(0,10),from=new Date(harareNow.getTime()-6*86400000).toISOString().slice(0,10);
 const branchRows=await env.DB.prepare("SELECT id,name FROM branches WHERE status='active' ORDER BY name").all(),branches=[];
 for(const b of branchRows.results||[]){
  const [learners,staff,attendance,payments,expenses,reception,pending]=await Promise.all([
   env.DB.prepare("SELECT COUNT(*) AS n FROM learners WHERE branch_id=? AND status='active'").bind(b.id).first(),
   env.DB.prepare("SELECT COUNT(*) AS n FROM users WHERE branch_id=? AND active=1 AND COALESCE(app_role,role) NOT IN ('parent','owner','administrator')").bind(b.id).first(),
   env.DB.prepare("SELECT COUNT(*) AS total,SUM(CASE WHEN status='present' THEN 1 ELSE 0 END) AS present,SUM(CASE WHEN status='late' THEN 1 ELSE 0 END) AS late,SUM(CASE WHEN status='absent' THEN 1 ELSE 0 END) AS absent FROM attendance WHERE branch_id=? AND attendance_date BETWEEN ? AND ?").bind(b.id,from,to).first(),
   env.DB.prepare("SELECT COUNT(*) AS count,COALESCE(SUM(amount_minor),0) AS amount FROM payments WHERE branch_id=? AND substr(paid_at,1,10) BETWEEN ? AND ?").bind(b.id,from,to).first(),
   env.DB.prepare("SELECT COUNT(*) AS count,COALESCE(SUM(CAST(COALESCE(json_extract(data_json,'$.amountCents'),json_extract(data_json,'$.amount_minor'),0) AS INTEGER)),0) AS amount FROM app_records WHERE entity_type='expense' AND branch_id=? AND deleted_at IS NULL AND COALESCE(json_extract(data_json,'$.date'),substr(updated_at,1,10)) BETWEEN ? AND ?").bind(b.id,from,to).first(),
   env.DB.prepare("SELECT COUNT(*) AS n FROM app_records WHERE entity_type='reception_record' AND branch_id=? AND deleted_at IS NULL AND substr(updated_at,1,10) BETWEEN ? AND ?").bind(b.id,from,to).first(),
   env.DB.prepare("SELECT COUNT(*) AS n FROM receipt_void_requests WHERE branch_id=? AND status='pending'").bind(b.id).first()
  ]);
  const total=Number(attendance?.total||0),present=Number(attendance?.present||0),late=Number(attendance?.late||0),absent=Number(attendance?.absent||0),pendingCount=Number(pending?.n||0);
  const rate=total?Math.round(((present+late*0.5)/total)*100):null,score=rate===null?null:Math.max(0,Math.round(rate-Math.min(pendingCount*5,25)));
  let status="Not enough data";if(rate!==null)status=score>=90&&pendingCount===0?"Strong":score<75||pendingCount>=3?"Needs attention":"Watch";else if(pendingCount>0)status="Needs attention";
  const strengths=[],attentionNotes=[];
  if(rate!==null&&rate>=90)strengths.push("Attendance is strong at "+rate+"%.");
  if(pendingCount===0)strengths.push("No receipt-void approvals are waiting.");
  if(Number(payments?.count||0)>0)strengths.push("Payment activity was recorded this week.");
  if(rate===null)attentionNotes.push("No attendance records were recorded in this period.");else if(rate<75)attentionNotes.push("Attendance needs attention ("+rate+"%).");else if(rate<90)attentionNotes.push("Attendance is below the strong-performance target ("+rate+"%).");
  if(pendingCount>0)attentionNotes.push(pendingCount+" receipt-void approval(s) are still pending.");
  if(Number(payments?.count||0)===0)attentionNotes.push("No payments were recorded in this period.");
  if(Number(expenses?.count||0)===0)attentionNotes.push("No expense entries were recorded in this period.");
  branches.push({id:b.id,name:b.name,learners:Number(learners?.n||0),staff:Number(staff?.n||0),attendanceTotal:total,present,late,absent,attendanceRate:rate,paymentCount:Number(payments?.count||0),paymentsMinor:Number(payments?.amount||0),expenseCount:Number(expenses?.count||0),expensesMinor:Number(expenses?.amount||0),receptionCount:Number(reception?.n||0),pendingApprovals:pendingCount,score,status,strengths,attention:attentionNotes});
 }
 const ranked=branches.filter(b=>b.score!==null).sort((a,b)=>b.score-a.score||a.name.localeCompare(b.name));ranked.forEach((b,i)=>b.rank=i+1);
 return {period:{from,to,label:"Last 7 days"},generatedAt:new Date().toISOString(),rankingBasis:"Attendance rate adjusted for pending receipt-void approvals; branches without attendance data are not ranked.",branches};
}
async function runWeeklyBranchReview(env) {
 const report=await buildBranchPerformanceReport(env),weekKey=report.period.from,now=new Date().toISOString();
 const admins=await env.DB.prepare("SELECT id FROM users WHERE active=1 AND role IN ('owner','administrator')").all();
 const strong=report.branches.filter(b=>b.status==="Strong").length,attention=report.branches.filter(b=>b.status==="Needs attention").length;
 const title="Weekly branch performance review",message=report.branches.length+" active branch(es): "+strong+" strong, "+attention+" need attention. Open Branch Performance in TinyToes to review the full report.";
 for(const admin of admins.results||[]){
  const old=await env.DB.prepare("SELECT id FROM admin_weekly_notifications WHERE user_id=? AND week_key=?").bind(admin.id,weekKey).first();if(old)continue;
  const id=crypto.randomUUID();
  await env.DB.prepare("INSERT INTO admin_weekly_notifications (id,user_id,week_key,title,message,report_json,created_at) VALUES (?,?,?,?,?,?,?)").bind(id,admin.id,weekKey,title,message,JSON.stringify(report),now).run();
  const devices=await env.DB.prepare("SELECT id,token FROM push_devices WHERE user_id=? AND role IN ('owner','administrator')").bind(admin.id).all();
  for(const d of devices.results||[]){try{const sent=await sendFirebaseMessage(env,d.token,{title,body:message,route:"alerts",url:"./",eventId:id});const code=String(sent.result?.error?.details?.[0]?.errorCode||sent.result?.error?.status||"");if(!sent.ok&&(sent.status===404||code==="UNREGISTERED"||code==="NOT_FOUND"))await env.DB.prepare("DELETE FROM push_devices WHERE id=?").bind(d.id).run();}catch(e){console.error("Weekly branch push failed",e?.message||String(e))}}
 }
}

export default {async fetch(req,env){
 const origin=req.headers.get("Origin");
 if(origin&&!allowedOrigin(origin))return json({error:"Origin not allowed"},403);
 const cors={"Access-Control-Allow-Origin":origin||"https://tinytoes-1sn.pages.dev","Access-Control-Allow-Credentials":"true","Access-Control-Allow-Methods":"GET,POST,PATCH,DELETE,OPTIONS","Access-Control-Allow-Headers":"Content-Type,X-Setup-Key","Vary":"Origin"};
 if(req.method==="OPTIONS")return new Response(null,{status:204,headers:cors});
 let actor=null;const path=new URL(req.url).pathname,send=async(d,s=200,h={})=>{if(actor&&["POST","PATCH","DELETE"].includes(req.method)&&s<400&&!["/api/login","/api/logout","/api/setup"].includes(path)&&env.REALTIME){try{await env.REALTIME.getByName("tinytoes-school").broadcast({type:"refresh",changedAt:new Date().toISOString()})}catch(e){console.error("Realtime broadcast failed",e?.message||String(e))}}if(actor&&["POST","PATCH","DELETE"].includes(req.method)&&s<400&&!path.startsWith("/api/push/")&&!["/api/login","/api/logout","/api/setup"].includes(path)){try{await dispatchAdminActivityPush(env,actor,path,d)}catch(pushError){console.error("Admin activity push failed",pushError?.message||String(pushError))}}return json(d,s,{...cors,...h})};
 try{
  if(path==="/health"&&req.method==="GET"){const r=await env.DB.prepare("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name").all();return send({ok:true,service:"tinytoes-management-api",database:"connected",tables:r.results.map(x=>x.name)})}
  if(path==="/api/setup"&&req.method==="POST"){
   if(!env.SETUP_SECRET||req.headers.get("X-Setup-Key")!==env.SETUP_SECRET)return send({error:"Invalid setup key"},403);
   const c=await env.DB.prepare("SELECT COUNT(*) AS n FROM users").first();if(c.n!==0)return send({error:"Initial setup already completed"},409);
   const x=await req.json();if(!x.full_name||!x.username||!x.password||String(x.password).length<8)return send({error:"Full name, username and password of at least 8 characters required"},400);
   const id=crypto.randomUUID(),now=new Date().toISOString();
   await env.DB.prepare("INSERT INTO users (id,full_name,username,email,password_hash,role,branch_id,active,created_at,updated_at) VALUES (?,?,?,?,?,'owner',NULL,1,?,?)").bind(id,String(x.full_name).trim(),String(x.username).trim().toLowerCase(),x.email?String(x.email).trim().toLowerCase():null,await hashPass(String(x.password)),now,now).run();
   await audit(env,{id},null,"owner.initial_setup","user",id,{});return send({ok:true,message:"Owner account created. Sign in to continue."},201)
  }
  if(path==="/api/login"&&req.method==="POST"){
   const x=await req.json();if(!x.username||!x.password)return send({error:"Username and password required"},400);
   const u=await env.DB.prepare("SELECT id,full_name,username,email,password_hash,COALESCE(app_role,role) AS role,branch_id,learner_id,active FROM users WHERE username=? COLLATE NOCASE").bind(String(x.username).trim()).first();
   if(!u||!u.active||!(await checkPass(String(x.password),u.password_hash)))return send({error:"Invalid username or password"},401);
   const t=b64(crypto.getRandomValues(new Uint8Array(32))),now=new Date(),exp=new Date(now.getTime()+7*86400000).toISOString();
   await env.DB.prepare("INSERT INTO sessions (id,user_id,token_hash,expires_at,created_at) VALUES (?,?,?,?,?)").bind(crypto.randomUUID(),u.id,await sha(t),exp,now.toISOString()).run();
   await audit(env,u,u.branch_id,"user.login","session",null,{});delete u.password_hash;return send({ok:true,user:u},200,{"Set-Cookie":setCookie(t)})
  }
  if(path==="/api/logout"&&req.method==="POST"){const t=cookie(req);if(t)await env.DB.prepare("DELETE FROM sessions WHERE token_hash=?").bind(await sha(t)).run();return send({ok:true},200,{"Set-Cookie":setCookie("",0)})}
  if(path==="/api/public/branches"&&req.method==="GET"){
   const r=await env.DB.prepare("SELECT id,name FROM branches WHERE status='active' ORDER BY name").all();
   return send({branches:r.results});
  }
  const u=await userFor(req,env);actor=u;
  if(path==="/api/realtime"&&req.method==="GET"){
   if(!u)return send({error:"Authentication required"},401);
   if(req.headers.get("Upgrade")!=="websocket")return send({error:"WebSocket upgrade required"},426);
   return env.REALTIME.getByName("tinytoes-school").fetch(req);
  }

  if(path==="/api/push/register"&&req.method==="POST"){
   if(!u)return send({error:"Authentication required"},401);
   const x=await req.json(),token=String(x.token||""),platform=String(x.platform||"web");
   if(token.length<20||token.length>4096||!["web","android"].includes(platform))return send({error:"A valid push token and platform are required"},400);
   const now=new Date().toISOString();
   await env.DB.prepare("INSERT INTO push_devices (id,user_id,branch_id,role,token,platform,created_at,updated_at,last_seen_at) VALUES (?,?,?,?,?,?,?,?,?) ON CONFLICT(token) DO UPDATE SET user_id=excluded.user_id,branch_id=excluded.branch_id,role=excluded.role,platform=excluded.platform,updated_at=excluded.updated_at,last_seen_at=excluded.last_seen_at").bind(crypto.randomUUID(),u.id,u.branch_id||null,u.role,token,platform,now,now,now).run();
   return send({ok:true,registered:true});
  }
  if(path==="/api/push/test"&&req.method==="POST"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Only an Owner or Administrator can send a test notification"},403);
   const devices=await env.DB.prepare("SELECT id,token,platform FROM push_devices WHERE user_id=? ORDER BY last_seen_at DESC").bind(u.id).all();
   if(!devices.results?.length)return send({error:"No device is registered for push notifications. Enable Device Alerts or allow notifications in Android settings, then sign in again."},404);
   const results=[];
   for(const device of devices.results){
    try{
     const sent=await sendFirebaseMessage(env,device.token,{title:"TinyToes test notification",body:"Push notifications are reaching this device.",route:"alerts",url:"./",eventId:crypto.randomUUID()});
     results.push({ok:sent.ok,status:sent.status});
     const code=String(sent.result?.error?.details?.[0]?.errorCode||sent.result?.error?.status||"");
     if(!sent.ok&&(sent.status===404||code==="UNREGISTERED"||code==="NOT_FOUND"))await env.DB.prepare("DELETE FROM push_devices WHERE id=?").bind(device.id).run();
    }catch(error){results.push({ok:false,error:"Firebase send failed"});console.error("TinyToes test push failed",error?.message||String(error))}
   }
   const delivered=results.some(x=>x.ok);
   return send({ok:delivered,devices:results.length,results},delivered?200:502);
  }
  if(path==="/api/push/unregister"&&req.method==="POST"){
   if(!u)return send({error:"Authentication required"},401);
   const x=await req.json(),token=String(x.token||"");if(!token||token.length>4096)return send({error:"A valid push token is required"},400);
   await env.DB.prepare("DELETE FROM push_devices WHERE user_id=? AND token=?").bind(u.id,token).run();return send({ok:true,unregistered:true});
  }


  if(path==="/api/admin/branch-performance"&&req.method==="GET"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Only the Owner/Admin can view branch performance"},403);
   return send(await buildBranchPerformanceReport(env));
  }
  if(path==="/api/admin/weekly-reviews"&&req.method==="GET"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Only the Owner/Admin can view weekly reviews"},403);
   const rows=await env.DB.prepare("SELECT id,title,message,week_key,created_at,read_at,report_json FROM admin_weekly_notifications WHERE user_id=? ORDER BY created_at DESC LIMIT 12").bind(u.id).all();
   return send({reviews:(rows.results||[]).map(x=>({...x,report:x.report_json?JSON.parse(x.report_json):null}))});
  }
  const weeklyRead=path.match(/^\/api\/admin\/weekly-reviews\/([a-f0-9-]+)\/read$/i);
  if(weeklyRead&&req.method==="POST"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Only the Owner/Admin can update weekly reviews"},403);
   await env.DB.prepare("UPDATE admin_weekly_notifications SET read_at=COALESCE(read_at,?) WHERE id=? AND user_id=?").bind(new Date().toISOString(),weeklyRead[1],u.id).run();
   return send({ok:true});
  }

  if(path==="/api/me"&&req.method==="GET")return u?send({user:u}):send({error:"Authentication required"},401);

  if(path==="/api/pickup-qr/issue"&&req.method==="POST"){
   if(!u||!["owner","administrator","receptionist"].includes(u.role))return send({error:"Only an administrator or receptionist can issue a pickup QR"},403);
   const x=await req.json(),recordId=String(x.pickup_record_id||"");if(!recordId||recordId.length>160)return send({error:"A valid approved pickup record is required"},400);
   const rec=await env.DB.prepare("SELECT branch_id,data_json,deleted_at FROM app_records WHERE entity_type='reception_record' AND record_id=?").bind(recordId).first();if(!rec||rec.deleted_at)return send({error:"Pickup registration was not found on the server"},404);
   if(u.role!=="owner"&&u.role!=="administrator"&&rec.branch_id!==u.branch_id)return send({error:"You can only issue QR codes for your assigned branch"},403);
   const data=JSON.parse(rec.data_json||"{}");if(data.kind!=="authorized_pickup"||data.status!=="Approved"||String(data.branchId||"")!==String(rec.branch_id||""))return send({error:"Only an approved pickup registration can receive a QR code"},409);
   if(!data.pickupPinSalt||!/^[0-9a-f]{64}$/i.test(String(data.pickupPinHash||"")))return send({error:"This pickup registration needs a valid pickup PIN before QR can be issued"},409);
   const learner=await env.DB.prepare("SELECT id,full_name FROM learners WHERE branch_id=? AND status='active' AND lower(trim(full_name))=lower(trim(?)) LIMIT 1").bind(rec.branch_id,String(data.learner||"")).first();if(!learner)return send({error:"The learner must be registered and active in this branch before a pickup QR can be issued"},409);
   const now=new Date(),requested=Number(x.expires_in_hours||24);if(!Number.isFinite(requested)||requested<1||requested>168)return send({error:"QR expiry must be between 1 and 168 hours"},400);
   const token=b64(crypto.getRandomValues(new Uint8Array(32))),tokenHash=await sha(token),expires=new Date(now.getTime()+requested*3600000).toISOString();
   await env.DB.prepare("INSERT INTO pickup_qr_tokens (token_hash,branch_id,learner_id,pickup_record_id,issued_to_user_id,expires_at,revoked_at,created_at) VALUES (?,?,?,?,?,?,NULL,?)").bind(tokenHash,rec.branch_id,learner.id,recordId,u.id,expires,now.toISOString()).run();
   await audit(env,u,rec.branch_id,"pickup.qr_issued","authorized_pickup",recordId,{learner_id:learner.id,expires_at:expires});
   try{await dispatchRolePush(env,rec.branch_id,["receptionist"],u.id,{title:"Pickup QR issued",body:"An approved pickup QR code was issued. Staff confirmation is still required at collection.",route:"reception"})}catch(e){}
   return send({ok:true,token,expires_at:expires,learner_name:learner.full_name,collector_name:String(data.name||""),message:"QR issued. Scanning identifies the approved collector; staff must still verify the PIN and confirm release."},201);
  }
  if(path==="/api/pickup-qr/revoke"&&req.method==="POST"){
   if(!u||!["owner","administrator","receptionist"].includes(u.role))return send({error:"Not authorized to revoke pickup QR codes"},403);
   const x=await req.json(),recordId=String(x.pickup_record_id||"");if(!recordId)return send({error:"Pickup record ID is required"},400);
   const rec=await env.DB.prepare("SELECT branch_id FROM app_records WHERE entity_type='reception_record' AND record_id=? AND deleted_at IS NULL").bind(recordId).first();if(!rec)return send({error:"Pickup registration was not found"},404);
   if(u.role!=="owner"&&u.role!=="administrator"&&rec.branch_id!==u.branch_id)return send({error:"You can only revoke QR codes in your assigned branch"},403);
   const now=new Date().toISOString();const result=await env.DB.prepare("UPDATE pickup_qr_tokens SET revoked_at=? WHERE pickup_record_id=? AND branch_id=? AND revoked_at IS NULL").bind(now,recordId,rec.branch_id).run();
   await audit(env,u,rec.branch_id,"pickup.qr_revoked","authorized_pickup",recordId,{revoked_count:Number(result.meta?.changes||0)});
   try{await dispatchRolePush(env,rec.branch_id,["receptionist"],u.id,{title:"Pickup QR revoked",body:"A pickup QR authorisation was revoked. Check the reception register.",route:"reception"})}catch(e){}return send({ok:true,revoked:Number(result.meta?.changes||0)});
  }
  if(path==="/api/pickup-qr/verify"&&req.method==="POST"){
   if(!u||!["owner","administrator","branch_manager","receptionist","teacher"].includes(u.role))return send({error:"Only authorised school staff can scan pickup QR codes"},403);
   const x=await req.json(),token=String(x.token||""),pin=String(x.pin||"");if(token.length<30||token.length>100||!/^\d{6}$/.test(pin))return send({error:"A valid QR token and six-digit pickup PIN are required"},400);
   const tokenHash=await sha(token),row=await env.DB.prepare("SELECT t.branch_id,t.learner_id,t.pickup_record_id,t.expires_at,t.revoked_at,r.data_json,r.deleted_at FROM pickup_qr_tokens t JOIN app_records r ON r.entity_type='reception_record' AND r.record_id=t.pickup_record_id WHERE t.token_hash=?").bind(tokenHash).first();
   if(!row||row.revoked_at||row.deleted_at||new Date(row.expires_at).getTime()<=Date.now())return send({error:"QR code is invalid, expired or revoked"},404);
   if(u.role!=="owner"&&u.role!=="administrator"&&row.branch_id!==u.branch_id)return send({error:"This QR code belongs to another branch"},403);
   const data=JSON.parse(row.data_json||"{}");if(data.kind!=="authorized_pickup"||data.status!=="Approved")return send({error:"Pickup authorisation is no longer approved"},409);
   const attemptSince=new Date(Date.now()-15*60000).toISOString(),failed=await env.DB.prepare("SELECT COUNT(*) AS n FROM pickup_scan_events WHERE token_hash=? AND result='pin_failed' AND created_at>=?").bind(tokenHash,attemptSince).first();if(Number(failed?.n||0)>=5)return send({error:"Too many incorrect PIN attempts. This QR is temporarily locked; ask an administrator to review it."},429);
   const digest=await sha(String(data.pickupPinSalt||"")+":"+pin);if(!data.pickupPinSalt||digest!==String(data.pickupPinHash||"")){const now=new Date().toISOString();await env.DB.prepare("INSERT INTO pickup_scan_events (id,token_hash,branch_id,learner_id,pickup_record_id,scanned_by_user_id,scan_type,result,created_at) VALUES (?,?,?,?,?,?, 'pickup_identity','pin_failed',?)").bind(crypto.randomUUID(),tokenHash,row.branch_id,row.learner_id,row.pickup_record_id,u.id,now).run();return send({error:"Pickup PIN did not match. Do not release the learner."},403)}
   const now=new Date().toISOString();await env.DB.prepare("INSERT INTO pickup_scan_events (id,token_hash,branch_id,learner_id,pickup_record_id,scanned_by_user_id,scan_type,result,created_at) VALUES (?,?,?,?,?,?, 'pickup_identity','pin_verified_staff_confirmation_required',?)").bind(crypto.randomUUID(),tokenHash,row.branch_id,row.learner_id,row.pickup_record_id,u.id,now).run();
   await audit(env,u,row.branch_id,"pickup.qr_verified","authorized_pickup",row.pickup_record_id,{learner_id:row.learner_id});
   try{await dispatchRolePush(env,row.branch_id,["receptionist"],u.id,{title:"Pickup identity verified",body:"A pickup PIN was verified. Staff confirmation is still required before release.",route:"reception"})}catch(e){}
   return send({ok:true,verified:true,release_authorized:false,learner_name:String(data.learner||""),collector_name:String(data.name||""),relationship:String(data.relationship||""),message:"PIN verified. Staff confirmation is still required before release."});
  }
  if(path==="/api/pickup-qr/confirm-release"&&req.method==="POST"){
   if(!u||!["owner","administrator","branch_manager","receptionist","teacher"].includes(u.role))return send({error:"Only authorised school staff can confirm learner release"},403);
   const x=await req.json(),token=String(x.token||"").trim();
   if(token.length<30||token.length>100)return send({error:"A valid scanned pickup QR token is required"},400);
   const tokenHash=await sha(token);
   const row=await env.DB.prepare("SELECT t.branch_id,t.learner_id,t.pickup_record_id,t.expires_at,t.revoked_at,r.data_json,r.revision,r.deleted_at FROM pickup_qr_tokens t JOIN app_records r ON r.entity_type='reception_record' AND r.record_id=t.pickup_record_id WHERE t.token_hash=?").bind(tokenHash).first();
   if(!row||row.deleted_at)return send({error:"Pickup registration was not found"},404);
   if(u.role!=="owner"&&u.role!=="administrator"&&row.branch_id!==u.branch_id)return send({error:"This pickup belongs to another branch"},403);
   const data=JSON.parse(row.data_json||"{}");
   if(data.kind!=="authorized_pickup")return send({error:"This record is not an authorised pickup"},409);
   if(data.status==="Collected"||data.pickupReleasedAt)return send({error:"This learner has already been marked as collected"},409);
   if(row.revoked_at||new Date(row.expires_at).getTime()<=Date.now())return send({error:"QR code is expired or revoked. Do not release the learner."},409);
   if(data.status!=="Approved")return send({error:"Pickup authorisation is no longer approved"},409);
   const verified=await env.DB.prepare("SELECT id FROM pickup_scan_events WHERE token_hash=? AND result='pin_verified_staff_confirmation_required' ORDER BY created_at DESC LIMIT 1").bind(tokenHash).first();
   if(!verified)return send({error:"The QR and six-digit PIN must be verified before staff can confirm release"},409);
   const prior=await env.DB.prepare("SELECT id FROM pickup_scan_events WHERE token_hash=? AND result='release_confirmed' LIMIT 1").bind(tokenHash).first();
   if(prior)return send({error:"This pickup has already been confirmed"},409);
   const now=new Date().toISOString(),updated={...data,status:"Collected",pickupReleasedAt:now,pickupReleasedBy:u.id};
   const results=await env.DB.batch([
    env.DB.prepare("UPDATE app_records SET data_json=?,revision=revision+1,updated_at=?,updated_by=? WHERE entity_type='reception_record' AND record_id=? AND branch_id=? AND revision=? AND deleted_at IS NULL AND EXISTS (SELECT 1 FROM pickup_qr_tokens WHERE token_hash=? AND revoked_at IS NULL AND expires_at>?)").bind(JSON.stringify(updated),now,u.id,row.pickup_record_id,row.branch_id,Number(row.revision||0),tokenHash,now),
    env.DB.prepare("UPDATE pickup_qr_tokens SET revoked_at=? WHERE token_hash=? AND revoked_at IS NULL AND EXISTS (SELECT 1 FROM app_records WHERE entity_type='reception_record' AND record_id=? AND json_extract(data_json,'$.pickupReleasedAt')=?)").bind(now,tokenHash,row.pickup_record_id,now),
    env.DB.prepare("INSERT INTO pickup_scan_events (id,token_hash,branch_id,learner_id,pickup_record_id,scanned_by_user_id,scan_type,result,created_at) SELECT ?,?,?,?,?,?,'release_confirmation','release_confirmed',? WHERE EXISTS (SELECT 1 FROM app_records WHERE entity_type='reception_record' AND record_id=? AND json_extract(data_json,'$.pickupReleasedAt')=?)").bind(crypto.randomUUID(),tokenHash,row.branch_id,row.learner_id,row.pickup_record_id,u.id,now,row.pickup_record_id,now)
   ]);
   if(Number(results[0]?.meta?.changes||0)!==1)return send({error:"Pickup record changed on another device. Refresh and verify again; release was not confirmed."},409);
   await audit(env,u,row.branch_id,"pickup.release_confirmed","authorized_pickup",row.pickup_record_id,{learner_id:row.learner_id,verified_scan_id:verified.id});
   try{await dispatchRolePush(env,row.branch_id,["receptionist"],u.id,{title:"Learner pickup confirmed",body:"An authorised learner collection has been confirmed and recorded.",route:"reception"})}catch(e){}
   return send({ok:true,release_authorized:true,status:"Collected",released_at:now,message:"Staff confirmation recorded. The pickup QR has been invalidated."});
  }
  if(path==="/api/void-settings"&&req.method==="GET"){
   if(!u)return send({error:"Authentication required"},401);
   const row=await env.DB.prepare("SELECT auto_limit_minor,updated_at FROM void_settings WHERE id=1").first();
   return send({auto_limit_minor:row?.auto_limit_minor??null,unlimited:row?.auto_limit_minor==null,updated_at:row?.updated_at||null});
  }
  if(path==="/api/void-settings"&&req.method==="PATCH"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Only an Owner or Administrator can change void approval settings"},403);
   const x=await req.json(),limit=x.auto_limit_minor;
   if(!(limit===null||(Number.isSafeInteger(limit)&&limit>=0&&limit<=100000000)))return send({error:"Set Unlimited or a valid non-negative amount in cents"},400);
   const now=new Date().toISOString();
   await env.DB.prepare("UPDATE void_settings SET auto_limit_minor=?,updated_by=?,updated_at=? WHERE id=1").bind(limit,u.id,now).run();
   await audit(env,u,null,"void.settings_updated","settings","receipt_void",{auto_limit_minor:limit});
   return send({ok:true,auto_limit_minor:limit,unlimited:limit===null,updated_at:now});
  }
  if(path==="/api/void-requests"&&req.method==="GET"){
   if(!u)return send({error:"Authentication required"},401);
   let sql="SELECT v.*,r.data_json AS receipt_json,c.full_name AS cashier_name FROM receipt_void_requests v LEFT JOIN app_records r ON r.entity_type='receipt' AND r.record_id=v.receipt_id LEFT JOIN users c ON c.id=v.cashier_id";
   const params=[];
   if(u.role==="cashier"){sql+=" WHERE v.cashier_id=?";params.push(u.id)}
   else if(u.role==="branch_manager"){sql+=" WHERE v.branch_id=?";params.push(u.branch_id)}
   else if(!["owner","administrator","accountant"].includes(u.role))return send({error:"Not authorized"},403);
   sql+=" ORDER BY v.created_at DESC LIMIT 200";
   const rows=await env.DB.prepare(sql).bind(...params).all();
   return send({requests:(rows.results||[]).map(v=>({...v,receipt:JSON.parse(v.receipt_json||"{}"),receipt_json:undefined}))});
  }
  const voidDecision=path.match(/^\/api\/void-requests\/([a-f0-9-]+)\/decision$/i);
  if(voidDecision&&req.method==="POST"){
   if(!u)return send({error:"Authentication required"},401);
   const x=await req.json();if(typeof x.approved!=="boolean")return send({error:"Choose approve or reject"},400);
   const result=await decideVoidRequest(env,u,voidDecision[1],x.approved,x.reason||"");
   return result.ok?send(result):send({error:result.error},result.status||400);
  }
  const voidReceipt=path.match(/^\/api\/receipts\/([^/]+)\/void$/i);
  if(voidReceipt&&req.method==="POST"){
   if(!u)return send({error:"Authentication required"},401);
   const x=await req.json(),requestId=String(x.request_id||crypto.randomUUID());
   const result=await submitVoidRequest(env,u,String(x.branch_id||u.branch_id||""),voidReceipt[1],x.reason,requestId);
   return result.ok?send(result,201):send({error:result.error},result.status||400);
  }

  if(path==="/api/branches"&&req.method==="GET"){
   if(!u)return send({error:"Authentication required"},401);
   const r=(u.role==="owner"||u.role==="administrator")?await env.DB.prepare("SELECT id,name,address,phone,email,status,created_at,updated_at FROM branches ORDER BY name").all():await env.DB.prepare("SELECT id,name,address,phone,email,status,created_at,updated_at FROM branches WHERE id=? ORDER BY name").bind(u.branch_id).all();
   return send({branches:r.results})
  }
  if(path==="/api/branches"&&req.method==="POST"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const x=await req.json();if(!x.name||!String(x.name).trim())return send({error:"Branch name required"},400);
   const id=crypto.randomUUID(),now=new Date().toISOString();await env.DB.prepare("INSERT INTO branches (id,name,address,phone,email,status,created_at,updated_at) VALUES (?,?,?,?,?,'active',?,?)").bind(id,String(x.name).trim(),x.address||null,x.phone||null,x.email||null,now,now).run();
   await audit(env,u,id,"branch.created","branch",id,{name:x.name});return send({ok:true,branch:{id,name:String(x.name).trim(),address:x.address||null,phone:x.phone||null,email:x.email||null,status:"active"}},201)
  }
  const m=path.match(/^\/api\/branches\/([a-f0-9-]+)$/i);
  if(m&&req.method==="PATCH"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const id=m[1],x=await req.json(),old=await env.DB.prepare("SELECT id FROM branches WHERE id=?").bind(id).first();if(!old)return send({error:"Branch not found"},404);
   const keys=["name","address","phone","email","status"],sets=[],vals=[];for(const k of keys)if(Object.prototype.hasOwnProperty.call(x,k)){if(k==="status"&&!["active","inactive"].includes(x[k]))return send({error:"Invalid branch status"},400);sets.push(k+"=?");vals.push(x[k])}
   if(!sets.length)return send({error:"No supported fields supplied"},400);sets.push("updated_at=?");vals.push(new Date().toISOString(),id);
   await env.DB.prepare("UPDATE branches SET "+sets.join(",")+" WHERE id=?").bind(...vals).run();await audit(env,u,id,"branch.updated","branch",id,x);return send({ok:true})
  }

  if(path==="/api/users"&&req.method==="GET"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const r=await env.DB.prepare("SELECT id,full_name,username,email,COALESCE(app_role,role) AS role,branch_id,active,created_at,updated_at FROM users ORDER BY full_name").all();return send({users:r.results})
  }
  if(path==="/api/users"&&req.method==="POST"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const x=await req.json(),role=String(x.role||"cashier"),basic=["branch_manager","accountant","cashier","teacher","receptionist","parent"];const storedRole=role==="receptionist"?"teacher":role,appRole=role==="receptionist"?"receptionist":null;
   if(!(u.role==="owner"&&role==="administrator")&&!basic.includes(role))return send({error:"You cannot assign that role"},403);
   if(!x.full_name||!x.username||!x.password||String(x.password).length<8)return send({error:"Name, username and password (at least 8 characters) are required"},400);
   const branchId=x.branch_id||null;if(!["owner","administrator"].includes(role)&&!branchId)return send({error:"Select a branch for this account"},400);const learnerId=role==="parent"?String(x.learner_id||""):null;if(role==="parent"){if(!learnerId)return send({error:"A parent account must be linked to one learner"},400);const linked=await env.DB.prepare("SELECT id FROM learners WHERE id=? AND branch_id=? AND status='active'").bind(learnerId,branchId).first();if(!linked)return send({error:"The selected learner is not active in this branch"},400)}
   if(branchId){const br=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(branchId).first();if(!br)return send({error:"Selected branch is unavailable"},400)}
   const id=crypto.randomUUID(),now=new Date().toISOString();
   await env.DB.prepare("INSERT INTO users (id,full_name,username,email,password_hash,role,app_role,branch_id,learner_id,active,created_at,updated_at) VALUES (?,?,?,?,?,?,?,?,?,1,?,?)").bind(id,String(x.full_name).trim(),String(x.username).trim().toLowerCase(),x.email?String(x.email).trim().toLowerCase():null,await hashPass(String(x.password)),storedRole,appRole,branchId,learnerId,now,now).run();
   await audit(env,u,branchId,"user.created","user",id,{role,username:String(x.username).trim().toLowerCase()});
   return send({ok:true,user:{id,full_name:String(x.full_name).trim(),username:String(x.username).trim().toLowerCase(),email:x.email||null,role,branch_id:branchId,learner_id:learnerId,active:1}},201)
  }
  const um=path.match(/^\/api\/users\/([a-f0-9-]+)$/i);
  if(um&&req.method==="PATCH"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const id=um[1],x=await req.json(),target=await env.DB.prepare("SELECT id,COALESCE(app_role,role) AS role,branch_id,learner_id FROM users WHERE id=?").bind(id).first();if(!target)return send({error:"User not found"},404);const effectiveRole=Object.prototype.hasOwnProperty.call(x,"role")?String(x.role):target.role;const effectiveBranch=Object.prototype.hasOwnProperty.call(x,"branch_id")?x.branch_id:target.branch_id;const effectiveLearner=Object.prototype.hasOwnProperty.call(x,"learner_id")?x.learner_id:target.learner_id;if(effectiveBranch){const br=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(effectiveBranch).first();if(!br)return send({error:"Selected branch is unavailable"},400)}if(effectiveRole==="parent"){if(!effectiveBranch||!effectiveLearner)return send({error:"A parent account must be linked to one learner in its branch"},400);const linked=await env.DB.prepare("SELECT id FROM learners WHERE id=? AND branch_id=? AND status='active'").bind(effectiveLearner,effectiveBranch).first();if(!linked)return send({error:"The selected learner is not active in this branch"},400)}else if(Object.prototype.hasOwnProperty.call(x,"learner_id")&&x.learner_id){return send({error:"Only parent accounts can be linked to a learner"},400)}
   if(target.role==="owner"&&u.role!=="owner")return send({error:"Only the owner can manage an owner account"},403);
   if(target.role==="owner"&&id===u.id&&x.role&&x.role!=="owner")return send({error:"You cannot change your own owner role"},400);
   const fields=["full_name","email","role","branch_id","learner_id","active"],sets=[],vals=[];
   for(const k of fields)if(Object.prototype.hasOwnProperty.call(x,k)){if(k==="role"){const v=String(x[k]);if(!(u.role==="owner"&&v==="administrator")&&!["owner","administrator","branch_manager","accountant","cashier","teacher","receptionist","parent"].includes(v))return send({error:"Invalid role"},400);if(u.role!=="owner"&&["owner","administrator"].includes(v))return send({error:"Only the owner can assign administrator access"},403);sets.push("role=?");vals.push(v==="receptionist"?"teacher":v);sets.push("app_role=?");vals.push(v==="receptionist"?"receptionist":null);continue}if(k==="active"&&![0,1,false,true].includes(x[k]))return send({error:"Invalid account status"},400);sets.push(k+"=?");vals.push(k==="active"?(x[k]?1:0):x[k])}
   if(x.password){if(String(x.password).length<8)return send({error:"Password must be at least 8 characters"},400);sets.push("password_hash=?");vals.push(await hashPass(String(x.password)))}
   if(!sets.length)return send({error:"No supported fields supplied"},400);sets.push("updated_at=?");vals.push(new Date().toISOString(),id);
   await env.DB.prepare("UPDATE users SET "+sets.join(",")+" WHERE id=?").bind(...vals).run();await audit(env,u,target.branch_id,"user.updated","user",id,{fields:Object.keys(x).filter(k=>k!=="password")});return send({ok:true})
  }
  if(path==="/api/staff"&&req.method==="GET"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const r=await env.DB.prepare("SELECT s.id,s.branch_id,s.full_name,s.job_title,s.phone,s.email,s.status,s.created_at,s.updated_at,b.name AS branch_name FROM staff s LEFT JOIN branches b ON b.id=s.branch_id ORDER BY s.full_name").all();return send({staff:r.results})
  }
  if(path==="/api/staff"&&req.method==="POST"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const x=await req.json();if(!x.full_name||!x.branch_id)return send({error:"Staff name and branch are required"},400);
   const br=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(x.branch_id).first();if(!br)return send({error:"Select an active branch"},400);
   const id=crypto.randomUUID(),now=new Date().toISOString();
   await env.DB.prepare("INSERT INTO staff (id,branch_id,full_name,job_title,phone,email,status,created_at,updated_at) VALUES (?,?,?,?,?,?,'active',?,?)").bind(id,x.branch_id,String(x.full_name).trim(),x.job_title||null,x.phone||null,x.email||null,now,now).run();await audit(env,u,x.branch_id,"staff.created","staff",id,{full_name:x.full_name,job_title:x.job_title||null});return send({ok:true,staff:{id,branch_id:x.branch_id,full_name:String(x.full_name).trim(),job_title:x.job_title||null,status:"active"}},201)
  }
  const sm=path.match(/^\/api\/staff\/([a-f0-9-]+)$/i);
  if(sm&&req.method==="PATCH"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const id=sm[1],x=await req.json(),target=await env.DB.prepare("SELECT id,branch_id FROM staff WHERE id=?").bind(id).first();if(!target)return send({error:"Staff record not found"},404);
   const fields=["full_name","job_title","phone","email","status","branch_id"],sets=[],vals=[];for(const k of fields)if(Object.prototype.hasOwnProperty.call(x,k)){if(k==="status"&&![ "active","inactive"].includes(x[k]))return send({error:"Invalid staff status"},400);sets.push(k+"=?");vals.push(x[k])}
   if(!sets.length)return send({error:"No supported fields supplied"},400);sets.push("updated_at=?");vals.push(new Date().toISOString(),id);await env.DB.prepare("UPDATE staff SET "+sets.join(",")+" WHERE id=?").bind(...vals).run();await audit(env,u,target.branch_id,"staff.updated","staff",id,{fields:Object.keys(x)});return send({ok:true})
  }



  if(path==="/api/attendance"&&req.method==="GET"){
   if(!u||!["owner","administrator","branch_manager","accountant","teacher"].includes(u.role))return send({error:"Not authorized"},403);
   const date=new URL(req.url).searchParams.get("date")||new Date().toISOString().slice(0,10);
   let branchId=new URL(req.url).searchParams.get("branch_id")||u.branch_id;
   if(!/^[0-9]{4}-\\d{2}-\\d{2}$/.test(date))return send({error:"Use a valid attendance date"},400);
   if(u.role==="branch_manager")branchId=u.branch_id;
   if(!branchId)return send({error:"Select a branch"},400);
   const branch=await env.DB.prepare("SELECT id FROM branches WHERE id=?").bind(branchId).first();if(!branch)return send({error:"Branch not found"},404);
   const r=await env.DB.prepare("SELECT l.id AS learner_id,l.full_name,l.class_name,COALESCE(a.status,'') AS attendance_status,COALESCE(a.notes,'') AS attendance_notes FROM learners l LEFT JOIN attendance a ON a.learner_id=l.id AND a.attendance_date=? WHERE l.branch_id=? AND l.status='active' ORDER BY l.class_name,l.full_name").bind(date,branchId).all();
   return send({date,branch_id:branchId,records:r.results});
  }
  if(path==="/api/attendance"&&req.method==="POST"){
   if(!u||!["owner","administrator","branch_manager","teacher"].includes(u.role))return send({error:"Not authorized"},403);
   const x=await req.json(),date=String(x.date||""),branchId=u.role==="branch_manager"?u.branch_id:String(x.branch_id||"");
   if(!/^[0-9]{4}-\\d{2}-\\d{2}$/.test(date)||!branchId||!Array.isArray(x.records)||!x.records.length||x.records.length>500)return send({error:"A valid date, branch and 1–500 attendance records are required"},400);
   const branch=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(branchId).first();if(!branch)return send({error:"Selected branch is unavailable"},400);
   const allowed=new Set(["present","absent","late","excused"]),ids=[...new Set(x.records.map(v=>String(v.learner_id||"")))];
   if(ids.length!==x.records.length)return send({error:"Duplicate learner in attendance submission"},400);
   const learners=await env.DB.prepare("SELECT id FROM learners WHERE branch_id=? AND status='active' AND id IN ("+ids.map(()=>"?").join(",")+")").bind(branchId,...ids).all();
   if(learners.results.length!==ids.length)return send({error:"One or more learners do not belong to this branch or are inactive"},400);
   const now=new Date().toISOString(),ops=[];
   for(const item of x.records){const status=String(item.status||"");if(!allowed.has(status))return send({error:"Invalid attendance status"},400);ops.push(env.DB.prepare("INSERT INTO attendance (id,branch_id,learner_id,attendance_date,status,notes,recorded_by,created_at) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT(learner_id,attendance_date) DO UPDATE SET status=excluded.status,notes=excluded.notes,recorded_by=excluded.recorded_by").bind(crypto.randomUUID(),branchId,String(item.learner_id),date,status,item.notes?String(item.notes).slice(0,500):null,u.id,now))}
   await env.DB.batch(ops);await audit(env,u,branchId,"attendance.saved","attendance",null,{date,count:ops.length});
   return send({ok:true,date,count:ops.length});
  }
  if(path==="/api/learners"&&req.method==="GET"){
   if(!u)return send({error:"Authentication required"},401);
   if(!["owner","administrator","branch_manager","accountant","cashier","teacher","receptionist","parent"].includes(u.role))return send({error:"Not authorized"},403);
   const sql="SELECT l.id,l.branch_id,l.full_name,l.date_of_birth,l.guardian_name,l.guardian_phone,l.class_name,l.enrollment_date,l.status,l.notes,l.created_at,l.updated_at,b.name AS branch_name FROM learners l LEFT JOIN branches b ON b.id=l.branch_id WHERE l.status!='deleted'";
   const r=(u.role==="owner"||u.role==="administrator")?await env.DB.prepare(sql+" ORDER BY l.full_name").all():u.role==="parent"?(u.learner_id?await env.DB.prepare(sql+" AND l.id=? AND l.branch_id=? ORDER BY l.full_name").bind(u.learner_id,u.branch_id).all():{results:[]}):await env.DB.prepare(sql+" AND l.branch_id=? ORDER BY l.full_name").bind(u.branch_id).all();
   return send({learners:r.results});
  }
  if(path==="/api/learners"&&req.method==="POST"){
   if(!u||!["owner","administrator","branch_manager","receptionist"].includes(u.role))return send({error:"Not authorized"},403);
   const x=await req.json();if(!x.full_name||!String(x.full_name).trim()||!x.branch_id)return send({error:"Learner name and branch are required"},400);
   if((u.role==="branch_manager"||u.role==="receptionist")&&x.branch_id!==u.branch_id)return send({error:"You can only add learners to your assigned branch"},403);
   const br=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(x.branch_id).first();if(!br)return send({error:"Selected branch is unavailable"},400);
   const status=x.status||"active";if(!["active","inactive"].includes(status))return send({error:"Invalid learner status"},400);
   const id=crypto.randomUUID(),now=new Date().toISOString();
   await env.DB.prepare("INSERT INTO learners (id,branch_id,full_name,date_of_birth,guardian_name,guardian_phone,class_name,enrollment_date,status,notes,created_at,updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)").bind(id,x.branch_id,String(x.full_name).trim(),x.date_of_birth||null,x.guardian_name||null,x.guardian_phone||null,x.class_name||null,x.enrollment_date||null,status,x.notes||null,now,now).run();
   await audit(env,u,x.branch_id,"learner.created","learner",id,{full_name:String(x.full_name).trim()});return send({ok:true,learner:{id,branch_id:x.branch_id,full_name:String(x.full_name).trim(),status}},201);
  }
  const lm=path.match(/^\/api\/learners\/([a-f0-9-]+)$/i);
  if(lm&&req.method==="PATCH"){
   if(!u||!["owner","administrator","branch_manager"].includes(u.role))return send({error:"Not authorized"},403);
   const id=lm[1],x=await req.json(),target=await env.DB.prepare("SELECT id,branch_id FROM learners WHERE id=?").bind(id).first();if(!target)return send({error:"Learner not found"},404);
   if(u.role==="branch_manager"&&target.branch_id!==u.branch_id)return send({error:"You can only edit learners in your assigned branch"},403);
   if(x.branch_id&&x.branch_id!==target.branch_id&&u.role!=="owner"&&u.role!=="administrator")return send({error:"Only an administrator can transfer a learner between branches"},403);
   if(x.branch_id){const br=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(x.branch_id).first();if(!br)return send({error:"Selected branch is unavailable"},400)}
   const fields=["full_name","date_of_birth","guardian_name","guardian_phone","class_name","enrollment_date","status","notes","branch_id"],sets=[],vals=[];
   for(const k of fields)if(Object.prototype.hasOwnProperty.call(x,k)){if(k==="status"&&!["active","inactive"].includes(x[k]))return send({error:"Invalid learner status"},400);if(k==="full_name"&&!String(x[k]||"").trim())return send({error:"Learner name cannot be empty"},400);sets.push(k+"=?");vals.push(x[k]=== ""?null:x[k])}
   if(!sets.length)return send({error:"No supported fields supplied"},400);
   sets.push("updated_at=?");vals.push(new Date().toISOString(),id);await env.DB.prepare("UPDATE learners SET "+sets.join(",")+" WHERE id=?").bind(...vals).run();
   await audit(env,u,target.branch_id,"learner.updated","learner",id,{fields:Object.keys(x)});return send({ok:true});
  }

  if(path==="/api/sync/pull"&&req.method==="GET"){
   if(!u)return send({error:"Authentication required"},401);
   const params=new URL(req.url).searchParams;
   let branchId=params.get("branch_id")||"";
   if(!["owner","administrator"].includes(u.role))branchId=u.branch_id||"";
   if(!["owner","administrator"].includes(u.role)&&!branchId)return send({records:[],server_time:new Date().toISOString(),branch_id:"",has_more:false,next_cursor:null});
   if(u.role==="parent"&&!u.learner_id)return send({records:[],server_time:new Date().toISOString(),branch_id:u.branch_id||"",has_more:false,next_cursor:null});
   if(branchId&&branchId!=="all"){const br=await env.DB.prepare("SELECT id FROM branches WHERE id=?").bind(branchId).first();if(!br)return send({error:"Branch not found"},404)}
   const since=params.get("since")||"";
   const cu=params.get("cursor_updated_at")||"",ct=params.get("cursor_entity_type")||"",cr=params.get("cursor_record_id")||"";
   if((cu||ct||cr)&&!(cu&&ct&&cr))return send({error:"A complete pagination cursor is required"},400);
   let sql="SELECT entity_type,record_id,branch_id,data_json,revision,updated_at,deleted_at FROM app_records";
   const where=[],vals=[];
   if(u.role==="parent"){where.push("((entity_type='learner' AND record_id=? AND branch_id=?) OR (entity_type IN ('attendance','care_log','receipt','parent_message','transport','fee_credit','credit_account') AND branch_id=? AND json_extract(data_json,'$.learnerId')=?) OR (entity_type='notice' AND branch_id=? AND EXISTS (SELECT 1 FROM learners pl WHERE pl.id=? AND pl.branch_id=app_records.branch_id AND (COALESCE(json_extract(data_json,'$.targetGroup'),'All Classes') IN ('All Classes','All') OR json_extract(data_json,'$.targetGroup')=pl.class_name))))");vals.push(u.learner_id,branchId,branchId,u.learner_id,branchId,u.learner_id)}else if(branchId&&branchId!=="all"){where.push("(branch_id=? OR branch_id IS NULL)");vals.push(branchId)}
   if(since){where.push("updated_at>?");vals.push(since)}
   if(cu){where.push("(updated_at>? OR (updated_at=? AND entity_type>?) OR (updated_at=? AND entity_type=? AND record_id>?))");vals.push(cu,cu,ct,cu,ct,cr)}
   if(where.length)sql+=" WHERE "+where.join(" AND ");
   sql+=" ORDER BY updated_at ASC,entity_type ASC,record_id ASC LIMIT 1000";
   const rows=await env.DB.prepare(sql).bind(...vals).all(),items=rows.results||[],last=items[items.length-1];
   return send({records:items.map(r=>({...r,data:JSON.parse(r.data_json||"{}")})),server_time:new Date().toISOString(),branch_id:branchId||"all",has_more:items.length===1000,next_cursor:items.length===1000?{updated_at:last.updated_at,entity_type:last.entity_type,record_id:last.record_id}:null});
  }
  if(path==="/api/sync/push"&&req.method==="POST"){
   if(!u)return send({error:"Authentication required"},401);
   const x=await req.json(),ops=x.operations;
   if(!Array.isArray(ops)||!ops.length||ops.length>200)return send({error:"Submit 1–200 queued operations"},400);
   const admins=["owner","administrator"],roleMap={branch_manager:["learner","attendance","care_log","notice","lesson_plan","transport"],receptionist:["learner","reception_record","reception_alert"],teacher:["attendance","care_log","notice","lesson_plan","parent_message"],parent:["parent_message"],cashier:["receipt","receipt_void_request","credit_account"],accountant:["expense","expense_recovery","transport","fee_credit","credit_account"]};
   const types=["learner","receipt","receipt_void_request","attendance","care_log","notice","expense","expense_recovery","notification","settings","lesson_plan","parent_message","transport","fee_credit","credit_account","reception_record","reception_alert"];
   let accepted=0,duplicates=0;const skipped=[],receiptAdjustments=[];
   for(const op of ops){
    const opId=String(op.op_id||""),type=String(op.entity_type||""),recordId=String(op.record_id||""),action=String(op.action||"upsert");
    if(!opId||opId.length>120||!types.includes(type)||!recordId||recordId.length>160||!["upsert","delete"].includes(action)){skipped.push({op_id:opId,error:"Invalid operation"});continue}
    if(!admins.includes(u.role)&&!(roleMap[u.role]||[]).includes(type)){skipped.push({op_id:opId,error:"Your role cannot update "+type});continue}
    if(["lesson_plan","parent_message","transport","fee_credit","credit_account","reception_record","reception_alert"].includes(type)&&action==="delete"){skipped.push({op_id:opId,error:"This record type is append/update only; deletion is not enabled"});continue}
    const data=op.data&&typeof op.data==="object"&&!Array.isArray(op.data)?op.data:{};
    const branchId=String(op.branch_id||data.branchId||u.branch_id||"");
    if(type!=="settings"&&!branchId){skipped.push({op_id:opId,error:"Branch is required"});continue}
    if(!admins.includes(u.role)&&branchId!==String(u.branch_id||"")){skipped.push({op_id:opId,error:"You can only sync your assigned branch"});continue}
    if(branchId){const br=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(branchId).first();if(!br){skipped.push({op_id:opId,error:"Branch is unavailable"});continue}}
    if(["fee_credit","credit_account"].includes(type)&&action==="upsert"){
     const learnerId=String(data.learnerId||"");
     const amount=Math.round(Number(type==="fee_credit"?(data.amountCents??data.amount_cents):(data.originalAmountCents??data.amountCents??data.amount_cents)));
     if(!learnerId||!Number.isSafeInteger(amount)||amount<=0){skipped.push({op_id:opId,error:"A linked learner and positive amount in cents are required"});continue}
     const learner=await env.DB.prepare("SELECT id FROM learners WHERE id=? AND branch_id=? AND status='active'").bind(learnerId,branchId).first();
     if(!learner){skipped.push({op_id:opId,error:"The selected learner is unavailable in this branch"});continue}
     if(type==="fee_credit"){
      const remaining=Math.round(Number(data.remainingCents??amount));
      if(!Number.isSafeInteger(remaining)||remaining<0||remaining>amount){skipped.push({op_id:opId,error:"Remaining fee credit must be between zero and the original credit amount"});continue}
      if(!Number.isInteger(Number(data.academicYear))||!Number.isInteger(Number(data.academicTerm))||Number(data.academicTerm)<1||Number(data.academicTerm)>3){skipped.push({op_id:opId,error:"Fee credit needs a valid academic year and term"});continue}
     }else{
      const outstanding=Math.round(Number(data.outstandingCents??amount));
      if(!Number.isSafeInteger(outstanding)||outstanding<0||outstanding>amount){skipped.push({op_id:opId,error:"Outstanding pay-later balance must be between zero and the original amount"});continue}
     }
    }
    if(type==="parent_message"&&action==="upsert"){
 const learnerId=String(data.learnerId||"");
 if(!learnerId){skipped.push({op_id:opId,error:"A learner is required for a private parent message"});continue}
 if(u.role==="parent"&&learnerId!==String(u.learner_id||"")){skipped.push({op_id:opId,error:"Parents can only message about their linked learner"});continue}
 const learner=await env.DB.prepare("SELECT id FROM learners WHERE id=? AND branch_id=? AND status='active'").bind(learnerId,branchId).first();
 if(!learner){skipped.push({op_id:opId,error:"The selected learner is unavailable in this branch"});continue}
 data.senderId=u.id;data.senderRole=u.role;data.senderName=u.full_name||u.username||"School user";data.sentAt=new Date().toISOString();
}
if(type==="lesson_plan"&&action==="upsert"){
 if(!String(data.title||"").trim()||!String(data.date||"").match(/^[0-9]{4}-[0-9]{2}-[0-9]{2}$/)){skipped.push({op_id:opId,error:"A lesson title and valid date are required"});continue}
 data.createdBy=u.id;data.teacherName=u.full_name||u.username||"Teacher";
}
if(type==="transport"&&action==="upsert"){
 if(!String(data.routeName||data.name||"").trim()){skipped.push({op_id:opId,error:"A transport route or service name is required"});continue}
 if(data.learnerId){const learner=await env.DB.prepare("SELECT id FROM learners WHERE id=? AND branch_id=? AND status='active'").bind(String(data.learnerId),branchId).first();if(!learner){skipped.push({op_id:opId,error:"The transport learner is unavailable in this branch"});continue}}
}
    if(type==="receipt_void_request"){
     if(action!=="upsert"||u.role!=="cashier"){skipped.push({op_id:opId,error:"Only cashiers can submit void requests"});continue}
     if(await env.DB.prepare("SELECT id FROM app_record_versions WHERE op_id=?").bind(opId).first()){duplicates++;continue}
     const vr=await submitVoidRequest(env,u,branchId,String(data.receiptId||data.receipt_id||""),data.reason,recordId);
     if(!vr.ok){skipped.push({op_id:opId,error:vr.error});continue}
     await env.DB.prepare("INSERT INTO app_record_versions (id,op_id,entity_type,record_id,branch_id,action,payload_json,client_updated_at,server_received_at,user_id) VALUES (?,?,?,?,?,?,?,?,?,?)").bind(crypto.randomUUID(),opId,type,recordId,branchId,"upsert",JSON.stringify(data),String(op.client_updated_at||""),new Date().toISOString(),u.id).run();
     accepted++;continue;
    }
    if(type==="receipt"&&action==="delete"){skipped.push({op_id:opId,error:"Receipts cannot be deleted. Submit a void request instead."});continue}
    if(type==="receipt"&&action==="upsert"&&(data.status==="Voided"||data.status==="Void Requested"||data.voidRequestId)){skipped.push({op_id:opId,error:"Receipt void status can only be changed by the server void workflow"});continue}
    if(type==="attendance"&&action==="upsert"){
     const learnerId=String(data.learnerId||data.learner_id||""),date=String(data.date||""),status=String(data.status||"").toLowerCase();
     if(!learnerId||!new RegExp("^[0-9]{4}-[0-9]{2}-[0-9]{2}$").test(date)||!["present","absent","late","excused"].includes(status)){skipped.push({op_id:opId,error:"Attendance needs a valid learner, date and status"});continue}
     const learner=await env.DB.prepare("SELECT id FROM learners WHERE id=? AND branch_id=? AND status='active'").bind(learnerId,branchId).first();
     if(!learner){skipped.push({op_id:opId,error:"Sync the learner before syncing attendance"});continue}
    }
    if(type==="receipt"&&action==="upsert"){
     const receiptNo=String(data.receiptNo||data.receipt_number||"").trim();
     const amount=Math.round(Number(data.totalCents||data.amount_minor||0));
     if(!receiptNo||!Number.isFinite(amount)||amount<=0){skipped.push({op_id:opId,error:"A receipt number and positive amount are required"});continue}
     const duplicateReceipt=await env.DB.prepare("SELECT record_id FROM app_records WHERE entity_type='receipt' AND branch_id=? AND deleted_at IS NULL AND printf('%04d', CAST(json_extract(data_json,'$.receiptNo') AS INTEGER)) = printf('%04d', CAST(? AS INTEGER)) AND record_id<>? LIMIT 1").bind(branchId,receiptNo,recordId).first();
     const duplicateLedgerReceipt=await env.DB.prepare("SELECT id FROM receipts WHERE branch_id=? AND printf('%04d', CAST(receipt_number AS INTEGER))=printf('%04d', CAST(? AS INTEGER)) AND id<>? LIMIT 1").bind(branchId,receiptNo,recordId).first();
     if(duplicateReceipt||duplicateLedgerReceipt){skipped.push({op_id:opId,error:"Receipt number "+receiptNo+" is already in use in this branch"});continue}
     const learnerId=String(data.learnerId||data.learner_id||"");
     if(learnerId){const learner=await env.DB.prepare("SELECT id FROM learners WHERE id=? AND branch_id=? AND status='active'").bind(learnerId,branchId).first();if(!learner){skipped.push({op_id:opId,error:"Receipt learner is unavailable in this branch"});continue}}
    }
    if(await env.DB.prepare("SELECT id FROM app_record_versions WHERE op_id=?").bind(opId).first()){duplicates++;continue}
    if(u.role==="receptionist"&&type==="learner"){
     if(action!=="upsert"){skipped.push({op_id:opId,error:"Receptionists can only register new learners"});continue}
     const feeFields=["termFeeCents","categoryFeesCents","categorySplitCents","termFeesByPeriod","feeSchedule","fee_schedule"];
     if(feeFields.some(k=>Object.prototype.hasOwnProperty.call(data,k))){skipped.push({op_id:opId,error:"Receptionists cannot set or change learner fees"});continue}
     const existingLearner=await env.DB.prepare("SELECT id FROM learners WHERE id=?").bind(recordId).first();
     if(existingLearner){skipped.push({op_id:opId,error:"Receptionists can only register new learners; editing is restricted"});continue}
    }
    const old=await env.DB.prepare("SELECT data_json,revision FROM app_records WHERE entity_type=? AND record_id=?").bind(type,recordId).first();
    if(type==="credit_account"&&u.role==="cashier"&&!old){skipped.push({op_id:opId,error:"Only an administrator or accountant can create a pay-later account"});continue}
    const oldData=old?JSON.parse(old.data_json||"{}"):{};
    if(type==="fee_credit"&&old){
     const priorRemaining=Math.round(Number(oldData.remainingCents||0)),nextRemaining=Math.round(Number(data.remainingCents??priorRemaining));
     if(String(data.learnerId||oldData.learnerId||"")!==String(oldData.learnerId||"")||Math.round(Number(data.amountCents||oldData.amountCents||0))!==Math.round(Number(oldData.amountCents||0))||nextRemaining>priorRemaining){skipped.push({op_id:opId,error:"Fee credit updates cannot change its learner or original amount, or increase the remaining balance"});continue}
    }
    if(type==="credit_account"&&old){
     const priorOutstanding=Math.round(Number(oldData.outstandingCents||0)),nextOutstanding=Math.round(Number(data.outstandingCents??priorOutstanding));
     if(String(data.learnerId||oldData.learnerId||"")!==String(oldData.learnerId||"")||Math.round(Number(data.originalAmountCents||oldData.originalAmountCents||0))!==Math.round(Number(oldData.originalAmountCents||0))||nextOutstanding>priorOutstanding){skipped.push({op_id:opId,error:"Pay-later updates cannot change its learner or original amount, or increase the outstanding balance"});continue}
     if(u.role==="cashier"){
      if(nextOutstanding>=priorOutstanding){skipped.push({op_id:opId,error:"A cashier repayment must reduce the outstanding balance"});continue}
      const receiptId=String(data.lastRepaymentReceiptId||"");
      const receiptRow=receiptId?await env.DB.prepare("SELECT branch_id,data_json,deleted_at FROM app_records WHERE entity_type='receipt' AND record_id=?").bind(receiptId).first():null;
      const receiptData=receiptRow&&!receiptRow.deleted_at?JSON.parse(receiptRow.data_json||"{}"):{};
      const repaymentAmount=Math.round(Number(data.lastRepaymentAmountCents||0));
      if(!receiptRow||receiptRow.branch_id!==branchId||receiptData.status==="Voided"||receiptData.status==="Void Requested"||String(receiptData.learnerId||"")!==String(oldData.learnerId||"")||!Number.isSafeInteger(repaymentAmount)||repaymentAmount<=0||repaymentAmount>priorOutstanding||priorOutstanding-nextOutstanding!==repaymentAmount||Math.round(Number(receiptData.totalCents||0))!==repaymentAmount){skipped.push({op_id:opId,error:"A matching valid repayment receipt must sync before reducing this account"});continue}
     }
    }
    const merged={...oldData,...data},now=new Date().toISOString(),revision=(old?.revision||0)+1;
    if(action==="upsert"&&type==="receipt"){
     const requested=String(merged.receiptNo||merged.receipt_number||"").trim();
     const collision=requested?await env.DB.prepare("SELECT id FROM receipts WHERE branch_id=? AND receipt_number=? AND id<>? LIMIT 1").bind(branchId,requested,recordId).first():null;
     if(collision){
      await env.DB.prepare("CREATE TABLE IF NOT EXISTS receipt_counters (branch_id TEXT PRIMARY KEY,next_number INTEGER NOT NULL DEFAULT 1)").run();
      const counter=await env.DB.prepare("INSERT INTO receipt_counters (branch_id,next_number) VALUES (?,(SELECT COALESCE(MAX(CAST(receipt_number AS INTEGER)),0)+1 FROM receipts WHERE branch_id=?)) ON CONFLICT(branch_id) DO UPDATE SET next_number=MAX(receipt_counters.next_number+1,(SELECT COALESCE(MAX(CAST(receipt_number AS INTEGER)),0)+1 FROM receipts WHERE branch_id=?)) RETURNING next_number").bind(branchId,branchId,branchId).first();
      const assigned=String(Number(counter?.next_number)||1).padStart(4,"0");
      merged.receiptNo=assigned;merged.receipt_number=assigned;data.receiptNo=assigned;data.receipt_number=assigned;
      receiptAdjustments.push({record_id:recordId,branch_id:branchId,requested,assigned});
     }
    }
    for(const k of ["categoryFeesCents","categorySplitCents"])if(oldData[k]&&data[k]&&typeof data[k]==="object")merged[k]={...oldData[k],...data[k]};
    if(["fee_credit","credit_account"].includes(type)&&old){
     const expectedRevision=Number(old.revision||0);
     const update=env.DB.prepare("UPDATE app_records SET data_json=?,revision=?,updated_at=?,updated_by=?,deleted_at=NULL WHERE entity_type=? AND record_id=? AND branch_id=? AND revision=? AND deleted_at IS NULL").bind(JSON.stringify(merged),revision,now,u.id,type,recordId,branchId,expectedRevision);
     const version=env.DB.prepare("INSERT INTO app_record_versions (id,op_id,entity_type,record_id,branch_id,action,payload_json,client_updated_at,server_received_at,user_id) SELECT ?,?,?,?,?,?,?,?,?,? WHERE changes()=1").bind(crypto.randomUUID(),opId,type,recordId,branchId,action,JSON.stringify(data),String(op.client_updated_at||""),now,u.id);
     const auditRow=env.DB.prepare("INSERT INTO audit_logs (id,user_id,branch_id,action,entity_type,entity_id,details_json,created_at) SELECT ?,?,?,?,?,?,?,? WHERE changes()=1").bind(crypto.randomUUID(),u.id,branchId,"sync."+action,type,recordId,JSON.stringify({op_id:opId,revision}),now);
     const result=await env.DB.batch([update,version,auditRow]);
     if(Number(result[0]?.meta?.changes||0)!==1){skipped.push({op_id:opId,error:"This credit or pay-later account changed on another device. Refresh and try again; no balance was overwritten."});continue}
     accepted++;continue;
    }
    const statements=[
     env.DB.prepare("INSERT INTO app_record_versions (id,op_id,entity_type,record_id,branch_id,action,payload_json,client_updated_at,server_received_at,user_id) VALUES (?,?,?,?,?,?,?,?,?,?)").bind(crypto.randomUUID(),opId,type,recordId,branchId||null,action,action==="delete"?null:JSON.stringify(data),String(op.client_updated_at||""),now,u.id),
     env.DB.prepare("INSERT INTO app_records (entity_type,record_id,branch_id,data_json,revision,updated_at,updated_by,deleted_at) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT(entity_type,record_id) DO UPDATE SET branch_id=excluded.branch_id,data_json=excluded.data_json,revision=excluded.revision,updated_at=excluded.updated_at,updated_by=excluded.updated_by,deleted_at=excluded.deleted_at").bind(type,recordId,branchId||null,JSON.stringify(merged),revision,now,u.id,action==="delete"?now:null)
    ];
    if(action==="upsert"&&type==="learner"){
     const name=String(merged.name||merged.full_name||"").trim();
     if(!name){skipped.push({op_id:opId,error:"Learner name is required"});continue}
     statements.push(env.DB.prepare("INSERT INTO learners (id,branch_id,full_name,guardian_name,guardian_phone,class_name,status,notes,created_at,updated_at) VALUES (?,?,?,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET branch_id=excluded.branch_id,full_name=excluded.full_name,guardian_name=excluded.guardian_name,guardian_phone=excluded.guardian_phone,class_name=excluded.class_name,status=excluded.status,notes=excluded.notes,updated_at=excluded.updated_at").bind(recordId,branchId,name,merged.guardian||merged.guardian_name||null,merged.phone||merged.guardian_phone||null,merged.group||merged.class_name||null,merged.active===false?"inactive":"active",merged.notes||null,now,now));
    }
    if(action==="upsert"&&type==="attendance"){
     const learnerId=String(merged.learnerId||merged.learner_id||""),date=String(merged.date||""),status=String(merged.status||"").toLowerCase();
     statements.push(env.DB.prepare("INSERT INTO attendance (id,branch_id,learner_id,attendance_date,status,notes,recorded_by,created_at) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT(learner_id,attendance_date) DO UPDATE SET id=excluded.id,branch_id=excluded.branch_id,status=excluded.status,notes=excluded.notes,recorded_by=excluded.recorded_by").bind(recordId,branchId,learnerId,date,status,merged.note||merged.notes||null,u.id,now));
    }
    if(action==="upsert"&&type==="receipt"){
     const receiptNo=String(merged.receiptNo||merged.receipt_number||"").trim(),amount=Math.max(0,Math.round(Number(merged.totalCents||merged.amount_minor||0)));
     if(receiptNo&&amount>0){
      const issuedAt=(merged.date||now.slice(0,10))+"T12:00:00.000Z";
      let learnerId=String(merged.learnerId||"")||null,paymentId=null;
      if(learnerId){
       const learner=await env.DB.prepare("SELECT id FROM learners WHERE id=? AND branch_id=?").bind(learnerId,branchId).first();
       if(learner){
        paymentId="pay-"+recordId;
        statements.push(env.DB.prepare("INSERT OR IGNORE INTO payments (id,branch_id,learner_id,amount_minor,currency,payment_method,reference,paid_at,recorded_by) VALUES (?,?,?,?,?,?,?,?,?)").bind(paymentId,branchId,learnerId,amount,"USD",merged.paymentMethod||"Cash",receiptNo,issuedAt,u.id));
       }else learnerId=null;
      }
      statements.push(env.DB.prepare("INSERT INTO receipts (id,branch_id,learner_id,payment_id,receipt_number,amount_minor,currency,fee_type,issued_at,issued_by) VALUES (?,?,?,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET learner_id=excluded.learner_id,payment_id=excluded.payment_id,receipt_number=excluded.receipt_number,amount_minor=excluded.amount_minor,fee_type=excluded.fee_type,issued_at=excluded.issued_at").bind(recordId,branchId,learnerId,paymentId,receiptNo,amount,"USD",merged.forText||"School Fees",issuedAt,u.id));
     }
    }
    if(action==="delete"&&type==="learner")statements.push(env.DB.prepare("UPDATE learners SET status='deleted',updated_at=? WHERE id=? AND branch_id=?").bind(now,recordId,branchId));
    if(action==="delete"&&type==="attendance")statements.push(env.DB.prepare("DELETE FROM attendance WHERE id=? AND branch_id=?").bind(recordId,branchId));
    if(action==="delete"&&type==="receipt"){
     statements.push(env.DB.prepare("DELETE FROM receipts WHERE id=? AND branch_id=?").bind(recordId,branchId));
     statements.push(env.DB.prepare("DELETE FROM payments WHERE id=? AND branch_id=?").bind("pay-"+recordId,branchId));
    }
    statements.push(env.DB.prepare("INSERT INTO audit_logs (id,user_id,branch_id,action,entity_type,entity_id,details_json,created_at) VALUES (?,?,?,?,?,?,?,?)").bind(crypto.randomUUID(),u.id,branchId||null,"sync."+action,type,recordId,JSON.stringify({op_id:opId,revision}),now));
    await env.DB.batch(statements);
    try { await dispatchSyncedEventPush(env,u,type,branchId,merged,recordId); } catch(pushError) { console.error("TinyToes event push dispatch failed",pushError?.message||String(pushError)); }
    accepted++;
   }
   return send({ok:true,accepted,duplicates,skipped,receipt_adjustments:receiptAdjustments,server_time:new Date().toISOString()});
  }
  return send({error:"Not found"},404)
 }catch(e){console.error("TinyToes API failure",path,e?.message||String(e));return send({error:"Server error; request could not be completed",detail:String(e?.message||e).slice(0,180)},500)}
},async scheduled(controller,env,ctx){ctx.waitUntil(runWeeklyBranchReview(env));}};