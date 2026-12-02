/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
/** Conservative connected-output inventory check, not physical SPL or active-route proof. */
final class StudioHearingGuard {
    private StudioHearingGuard(){}
    static boolean speakerOnlyCandidate(Context context){
        try{
            AudioManager manager=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
            if(manager==null)return false;
            boolean speaker=false;
            for(AudioDeviceInfo device:manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)){
                int type=device.getType();
                if(type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)speaker=true;
                else if(type!=AudioDeviceInfo.TYPE_BUILTIN_EARPIECE&&type!=AudioDeviceInfo.TYPE_TELEPHONY)return false;
            }
            return speaker;
        }catch(RuntimeException unavailable){return false;}
    }
}
