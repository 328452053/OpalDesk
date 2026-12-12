package io.github.lengsukq.opaldesk.extensions.carplay.protocol;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.util.Arrays;
import java.util.Map;
import static io.github.lengsukq.opaldesk.extensions.carplay.protocol.AirPlayPairVerify.*;

/** PIN-authorized AirPlay first pairing; not an implementation of MFi accessory authentication. */
public final class AirPlayPairSetup {
    private AirPlayPairSetup(){}
    private static final int METHOD=0,SALT=2,PROOF=4;
    public static TrustedPeer setup(Identity local, byte[] localPublicKey, char[] userCode, Transport transport)
            throws IOException, GeneralSecurityException {
        if(local==null||transport==null||localPublicKey==null||localPublicKey.length!=32||userCode==null)
            throw new GeneralSecurityException("setup credentials required");
        char[] code=userCode.clone();byte[] session=null,encryption=null,signKey=null,accessoryKey=null;
        try {
            // Validate user input before any network exchange; never retry automatically or use a default PIN.
            if(code.length<4||code.length>16)throw new GeneralSecurityException("invalid setup code");
            for(char c:code)if(c<'0'||c>'9')throw new GeneralSecurityException("invalid setup code");
            var m2=reply(transport.exchange(tlv(Map.of(STATE,new byte[]{1},METHOD,new byte[]{0}))),2);
            try(var srp=new AirPlaySrpClient(required(m2,SALT,16,64),required(m2,PUBLIC_KEY,1,384),code)){
                var m4=reply(transport.exchange(tlv(Map.of(STATE,new byte[]{3},PUBLIC_KEY,srp.publicA(),PROOF,srp.proof()))),4);
                session=srp.verify(required(m4,PROOF,64,64));
            }
            encryption=derive(session,"Pair-Setup-Encrypt-Salt","Pair-Setup-Encrypt-Info");
            signKey=derive(session,"Pair-Setup-Controller-Sign-Salt","Pair-Setup-Controller-Sign-Info");
            Signature signer=Signature.getInstance("Ed25519");signer.initSign(local.signingKey());
            byte[] transcript=concat(signKey,local.id(),localPublicKey);signer.update(transcript);byte[] signature=signer.sign();
            // Ensure the supplied public key actually belongs to the local private key.
            Signature localVerifier=Signature.getInstance("Ed25519");localVerifier.initVerify(edPublic(localPublicKey));localVerifier.update(transcript);
            if(!localVerifier.verify(signature))throw new GeneralSecurityException("local identity mismatch");
            byte[] m5=aead(true,encryption,nonce("PS-Msg05"),tlv(Map.of(IDENTIFIER,local.id(),PUBLIC_KEY,localPublicKey,SIGNATURE,signature)),new byte[0]);
            var m6=reply(transport.exchange(tlv(Map.of(STATE,new byte[]{5},ENCRYPTED,m5))),6);
            var peer=decode(aead(false,encryption,nonce("PS-Msg06"),required(m6,ENCRYPTED,16,8192),new byte[0]));
            byte[] id=required(peer,IDENTIFIER,1,255),publicKey=required(peer,PUBLIC_KEY,32,32);
            accessoryKey=derive(session,"Pair-Setup-Accessory-Sign-Salt","Pair-Setup-Accessory-Sign-Info");
            Signature verifier=Signature.getInstance("Ed25519");verifier.initVerify(edPublic(publicKey));verifier.update(concat(accessoryKey,id,publicKey));
            if(!verifier.verify(required(peer,SIGNATURE,64,64)))throw new GeneralSecurityException("accessory signature rejected");
            return new TrustedPeer(id,publicKey);
        } finally {
            Arrays.fill(code,'\0');for(byte[] value:new byte[][]{session,encryption,signKey,accessoryKey})if(value!=null)Arrays.fill(value,(byte)0);
        }
    }
    private static Map<Integer,byte[]> reply(byte[] body,int state)throws IOException{
        var fields=decode(body);if(fields.containsKey(ERROR)||required(fields,STATE,1,1)[0]!=(byte)state)throw new IOException("pair setup rejected");return fields;
    }
}
