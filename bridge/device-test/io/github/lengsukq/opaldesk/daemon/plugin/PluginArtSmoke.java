package io.github.lengsukq.opaldesk.daemon.plugin;

import io.github.lengsukq.opaldesk.daemon.BridgeBuildConfig;
import java.io.File;
import java.io.FileInputStream;
import java.security.KeyFactory;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/** Runs in a temporary app_process, with no daemon, installed package store or service activation. */
public final class PluginArtSmoke {
    public static void main(String[] args) throws Exception {
        if(args.length!=1)throw new IllegalArgumentException("Temporary test directory required");
        var key=KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(
                Base64.getDecoder().decode(BridgeBuildConfig.OFFICIAL_PLUGIN_PUBLIC_KEY)));
        for(var id:OfficialPluginVerifier.Id.values()){
            var path=new File(args[0],id.value+".oplugin");
            try(var input=new FileInputStream(path)){
                var pkg=OfficialPluginPackage.read(input,key,id,"arm64-v8a",1);
                try(var payload=pkg.openPayload()){
                    var entry=PluginCodeRuntime.prepareRegistered(id,OfficialPluginCodePayload.read(payload,id==OfficialPluginVerifier.Id.MOONLIGHT),pkg.manifest.hostApi);
                    if(entry.apiVersion()!=pkg.manifest.hostApi||entry.settings()==null)throw new IllegalStateException("Bad entry");
                    System.out.println("ART_SMOKE_PASS "+id.value+" api="+entry.apiVersion()+" settings="+entry.settings().options.size());
                }
            }
        }
    }
}
