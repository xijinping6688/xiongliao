import com.xiongliao.app.*;
import org.json.*;
import java.security.*;
public class Test{
 static int pass=0,fail=0;
 static void ck(String n,boolean c){System.out.println((c?"PASS ":"FAIL ")+n); if(c)pass++;else fail++;}
 public static void main(String[] a)throws Exception{
  // phone normalize variants converge
  String n1=Account.normalize("phone","151 9241 0683");
  String n2=Account.normalize("phone","+8613800000000");
  String n3=Account.normalize("phone","8613800000000");
  ck("phone normalize converge",n1.equals(n2)&&n2.equals(n3)&&n1.startsWith("+86"));
  ck("phone validate",Account.validate("phone",n1)==null);
  ck("email normalize",Account.normalize("email"," A@B.COM ").equals("a@b.com"));
  KeyPair alice=Crypto.newIdentity(), bob=Crypto.newIdentity();
  String aPub=Crypto.b64(alice.getPublic().getEncoded()), bPub=Crypto.b64(bob.getPublic().getEncoded());
  JSONObject id=new JSONObject(); id.put("name","大雄"); id.put("pub",aPub);
  id.put("priv",Crypto.b64(alice.getPrivate().getEncoded()));
  id.put("accountType","phone"); id.put("accountId",n1);
  // login blob local-first
  JSONObject blob=Account.makeLoginBlob(id,"phone",n1,"password123");
  JSONObject opened=Account.openLoginBlob(blob,"password123");
  ck("login blob opens",opened!=null&&n1.equals(opened.optJSONObject("identity").optString("accountId")));
  ck("wrong password rejected",Account.openLoginBlob(blob,"wrongwrong")==null);
  // discovery card publish/search verify
  JSONObject card=Account.makeDiscoveryCard("大雄",aPub,"phone",n1,alice.getPrivate());
  ck("discovery card verify",Account.verifyDiscoveryCard(card,"phone",n2));
  JSONObject tamper=new JSONObject(card.toString()); tamper.put("name","冒充");
  ck("discovery tamper rejected",!Account.verifyDiscoveryCard(tamper,"phone",n1));
  ck("discovery wrong account rejected",!Account.verifyDiscoveryCard(card,"phone",Account.normalize("phone","13800138000")));
  // friend request bundle bob->alice
  JSONObject fr=new JSONObject(); fr.put("type","friend-request"); fr.put("fromName","Bob");
  String bundle=Crypto.encryptTo(bob.getPrivate(),bPub,"Bob",aPub,fr);
  JSONObject got=Crypto.decryptDm(alice.getPrivate(),new JSONObject(bundle));
  ck("friend-request bundle roundtrip",got!=null&&"friend-request".equals(got.optString("type"))&&bPub.equals(got.optString("_senderPub")));
  // chat msg bundle
  JSONObject msg=new JSONObject(); msg.put("type","msg"); msg.put("kind","text"); msg.put("body","你好");
  String b2=Crypto.encryptTo(alice.getPrivate(),aPub,"大雄",bPub,msg);
  JSONObject got2=Crypto.decryptDm(bob.getPrivate(),new JSONObject(b2));
  ck("chat bundle roundtrip",got2!=null&&"你好".equals(got2.optString("body")));
  ck("sealed sender: bundle hides sender pub",!b2.contains(aPub));
  // recovery
  String rc=Account.generateRecoveryCode();
  JSONObject rb=Account.makeRecoveryBlob(id,"phone",n1,rc);
  ck("recovery opens",Account.openRecoveryBlob(rb,rc)!=null);
  // avatar discovery card signed + tamper rejected; handle uniqueness earliest wins logic
  JSONObject acard=Account.makeDiscoveryCard("大雄",aPub,"handle","大雄!",alice.getPrivate(),"aGVsbG8=");
  ck("avatar card verify (chinese handle)",Account.verifyDiscoveryCard(acard,"handle","大雄!"));
  JSONObject atamper=new JSONObject(acard.toString()); atamper.put("avatarB64","dGFtcGVy");
  ck("avatar tamper rejected",!Account.verifyDiscoveryCard(atamper,"handle","大雄!"));
  ck("old card without avatar still verifies",Account.verifyDiscoveryCard(card,"phone",n1));
  ck("story alive 23h",TgFeatures.storyAlive(0,23L*3600000));
  ck("story dead 25h",!TgFeatures.storyAlive(0,25L*3600000));
  ck("spoiler mask",TgFeatures.hasSpoiler("a||secret||b")&&!TgFeatures.maskSpoiler("a||secret||b").contains("secret"));
  ck("strip format",TgFeatures.stripFormat("**a** `b` ~~c~~").equals("a b c"));
  ck("auto delete due",TgFeatures.autoDeleteDue(0,7,8L*86400000)&&!TgFeatures.autoDeleteDue(0,7,6L*86400000));
  ck("night wrap",TgFeatures.isNight(23,22,7)&&TgFeatures.isNight(3,22,7)&&!TgFeatures.isNight(12,22,7));
  ck("fmt bytes",TgFeatures.fmtBytes(1536).contains("KB"));
  // @username "1": claim -> search derivation roundtrip
  long claimTs=1700000000000L;
  JSONObject hcard=Account.makeDiscoveryCard("大雄",aPub,"handle","1",alice.getPrivate(),"",claimTs);
  ck("handle @1 card verify",Account.verifyDiscoveryCard(hcard,"handle","1"));
  ck("handle @1 ts preserved",hcard.optLong("ts")==claimTs);
  ck("handle @1 wrong handle rejected",!Account.verifyDiscoveryCard(hcard,"handle","2"));
  ck("handle topic deterministic",Account.discoveryTopic("handle","1").equals(Account.discoveryTopic("handle","1")));
  ck("handle hash deterministic",Account.accountHash("handle","1").equals(hcard.optString("accountHash")));
  ck("handle seed deterministic",java.util.Arrays.equals(Account.discoverySeed("handle","1"),Account.discoverySeed("handle","1")));
  JSONObject htamper=new JSONObject(hcard.toString()); htamper.put("pub",bPub);
  ck("handle @1 tamper rejected",!Account.verifyDiscoveryCard(htamper,"handle","1"));
  System.out.println("RESULT pass="+pass+" fail="+fail);
  if(fail>0)System.exit(1);
 }
}
