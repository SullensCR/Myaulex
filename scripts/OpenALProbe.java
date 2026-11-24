import java.util.function.BooleanSupplier;
import javax.sound.sampled.AudioFormat;
import myau.platform.audio.LibraryLWJGLOpenAL;
import org.lwjgl.openal.ALC10;
import paulscode.sound.SoundSystem;
import paulscode.sound.SoundSystemConfig;
import paulscode.sound.SoundSystemException;

/** Real Paulscode command/stream worker check, intended for ALSOFT_DRIVERS=null. */
public final class OpenALProbe {
    public static void main(String[] args) throws Exception {
        if(args.length>0 && args[0].equals("failure")) {
            SoundSystemConfig.setLogger(new paulscode.sound.SoundSystemLogger());
            LibraryLWJGLOpenAL library=new LibraryLWJGLOpenAL();
            try {library.init();throw new AssertionError("Unavailable audio device must fail initialization");}
            catch(SoundSystemException expected) { }
            finally {library.cleanup();}
            require(ALC10.alcGetCurrentContext()==0,"failed initialization retained a context");
            waitFor(()->!hasAudioWorkers(),"failed initialization left an audio worker");
            SoundSystem fallback=gameSoundSystem();
            require(ALC10.alcGetCurrentContext()==0,"silent fallback retained a native context");
            fallback.cleanup();
            waitFor(()->!hasAudioWorkers(),"silent fallback leaked a failed command worker");
            System.out.println("OpenAL failed-device cleanup and game silent fallback passed");return;
        }
        SoundSystemConfig.setCodec("ogg",paulscode.sound.codecs.CodecJOrbis.class);
        java.nio.file.Path root=java.nio.file.Path.of(System.getProperty("myau.projectDir","."));
        java.nio.file.Path musicPath;
        if(args.length>0) musicPath=java.nio.file.Path.of(args[0]);
        else {
            try(var reader=java.nio.file.Files.newBufferedReader(root.resolve(".assets/indexes/1.8.json"))) {
                String hash=new com.google.gson.JsonParser().parse(reader).getAsJsonObject().getAsJsonObject("objects")
                        .getAsJsonObject("minecraft/sounds/music/game/calm1.ogg").get("hash").getAsString();
                musicPath=root.resolve(".assets/objects/"+hash.substring(0,2)+"/"+hash);
            }
        }
        require(java.nio.file.Files.isRegularFile(musicPath),"Missing legitimate development Ogg audio asset");
        java.net.URL music=musicPath.toUri().toURL();
        SoundSystemConfig.setNumberNormalChannels(4);SoundSystemConfig.setNumberStreamingChannels(2);
        AudioFormat format=new AudioFormat(22050,16,1,true,false);
        byte[] pcm=new byte[22050*2];
        for(int cycle=0;cycle<2;cycle++) {
            SoundSystem system=gameSoundSystem();
            try {
                require(ALC10.alcGetCurrentContext()!=0,"missing process-wide context");
                long context=ALC10.alcGetCurrentContext();
                require(LibraryLWJGLOpenAL.libraryCompatible(),"library compatibility probe failed");
                require(ALC10.alcGetCurrentContext()==context,"compatibility probe disturbed active context");
                system.loadSound(pcm,format,"memory.wav");
                system.newSource(false,"buffer","memory.wav",true,1,2,3,SoundSystemConfig.ATTENUATION_ROLLOFF,1);
                system.play("buffer");waitFor(()->system.playing("buffer"),"buffered worker playback");
                system.setPosition("buffer",3,2,1);system.setPitch("buffer",.8f);
                var field=SoundSystem.class.getDeclaredField("soundLibrary");field.setAccessible(true);
                var library=(paulscode.sound.Library)field.get(system);
                paulscode.sound.Source buffer;
                synchronized(SoundSystemConfig.THREAD_SYNC) {buffer=library.getSources().get("buffer");}
                system.pause("buffer");waitFor(()->buffer.paused() && !buffer.playing(),"pause");
                system.play("buffer");waitFor(buffer::playing,"resume");
                system.newStreamingSource(false,"stream",music,"stream.ogg",true,0,0,0,SoundSystemConfig.ATTENUATION_NONE,0);
                system.play("stream");
                waitFor(()->system.playing("stream"),"streaming worker playback");
                system.stop("buffer");system.stop("stream");
                waitFor(()->!system.playing(),"stop");
            } finally {system.cleanup();}
            require(ALC10.alcGetCurrentContext()==0,"shutdown retained a context");
            waitFor(()->!hasAudioWorkers(),"shutdown retained a command/stream worker");
        }
        System.out.println("OpenAL passed: buffered/streamed worker playback, pause/resume, reload and cleanup");
    }
    private static SoundSystem gameSoundSystem() throws ReflectiveOperationException {
        var manager=new net.minecraft.client.audio.SoundManager(null,null);
        var type=Class.forName("net.minecraft.client.audio.SoundManager$SoundSystemStarterThread");
        var constructor=type.getDeclaredConstructor(net.minecraft.client.audio.SoundManager.class);
        constructor.setAccessible(true);
        return (SoundSystem)constructor.newInstance(manager);
    }
    private static boolean hasAudioWorkers() {
        return Thread.getAllStackTraces().keySet().stream().anyMatch(t->t.isAlive() &&
                (t instanceof paulscode.sound.CommandThread || t instanceof paulscode.sound.StreamThread));
    }
    private static void waitFor(BooleanSupplier condition,String message) throws InterruptedException {
        long deadline=System.nanoTime()+3_000_000_000L;
        while(!condition.getAsBoolean() && System.nanoTime()<deadline) Thread.sleep(10);
        require(condition.getAsBoolean(),message);
    }
    private static void require(boolean value,String message) {if(!value)throw new AssertionError(message);}
}
