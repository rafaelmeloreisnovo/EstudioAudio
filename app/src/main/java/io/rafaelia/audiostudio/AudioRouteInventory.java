/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.os.Build;
import java.io.IOException;

/** Android endpoints are logical routes, not a guaranteed physical transducer count. */
final class AudioRouteInventory {
    private AudioRouteInventory(){}
    static AudioDeviceInfo[] list(Context c, boolean input){
        AudioManager m=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
        return m==null?new AudioDeviceInfo[0]:m.getDevices(input?AudioManager.GET_DEVICES_INPUTS:AudioManager.GET_DEVICES_OUTPUTS);
    }
    static String label(AudioDeviceInfo d){
        if(d==null)return "TOKEN_VAZIO_ROTA_NAO_OBSERVADA";
        String type;
        switch(d.getType()){
            case AudioDeviceInfo.TYPE_BUILTIN_MIC:type="Microfone interno";break;
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:type="Alto-falante interno";break;
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE:type="Auricular";break;
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:type="Headset com fio";break;
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:type="Fone com fio";break;
            case AudioDeviceInfo.TYPE_USB_DEVICE:case AudioDeviceInfo.TYPE_USB_HEADSET:type="USB";break;
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:type="Bluetooth";break;
            default:type="Tipo Android "+d.getType();
        }
        return type+" #"+d.getId();
    }
    static String describe(Context c){
        String microphones="TOKEN_VAZIO";
        AudioManager m=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
        if(m!=null)try{microphones=Integer.toString(m.getMicrophones().size());}catch(IOException|RuntimeException ignored){}
        return Build.MODEL+" · entradas lógicas="+list(c,true).length+" · saídas lógicas="+list(c,false).length+
            " · microfones descritos pelo Android="+microphones;
    }
    static String active(AudioRecord r){
        String route=label(r.getRoutedDevice()),count="TOKEN_VAZIO";
        String mapping="TOKEN_VAZIO";
        try{
            java.util.List<android.media.MicrophoneInfo> microphones=r.getActiveMicrophones();
            count=Integer.toString(microphones.size());
            int direct=0,processed=0,unknown=0;
            for(android.media.MicrophoneInfo mic:microphones){
                for(android.util.Pair<Integer,Integer> channel:mic.getChannelMapping()){
                    if(channel.second==android.media.MicrophoneInfo.CHANNEL_MAPPING_DIRECT)direct++;
                    else if(channel.second==android.media.MicrophoneInfo.CHANNEL_MAPPING_PROCESSED)processed++;
                    else unknown++;
                }
            }
            mapping="diretos="+direct+" / processados="+processed+" / outros="+unknown;
        }catch(IOException|RuntimeException ignored){}
        return route+" · microfones ativos reportados="+count+" · mapeamentos "+mapping;
    }
}
