package com.baidu.che.codriver;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

/**
 * 手写的 DuerOS_Auto（com.baidu.che.codriver）对外 AIDL 接口 ICoDriverService。
 *
 * 依据反编译分析（work/docs/202612152103-DuerOS_Auto_config.tool调用分析与语音释放方案.md）：
 * - 服务端实现在 com.baidu.che.codriver.sdk.CoDriverService（exported=true，onBind 无权限校验）；
 * - descriptor 固定为 "com.baidu.che.codriver.ICoDriverService"；
 * - 事务码 1（FIRST_CALL_TRANSACTION）对应 sendCommand(pkg, cmd, param, data)，返回 String。
 *
 * 用法：绑定 action "com.baidu.che.codriver.StartService"（需 setPackage），
 * 调用 sendCommand(pkg, "asr.tool", "disable_asr"/"enable_asr", null) 控制 DuerOS 语音识别。
 */
public interface ICoDriverService extends IInterface {

    /** 向 DuerOS 命令分发器（CustomManager）发送一条命令；cmd 如 "asr.tool"，param 如 "disable_asr"。 */
    String sendCommand(String pkg, String cmd, String param, String data) throws RemoteException;

    abstract class Stub extends Binder implements ICoDriverService {
        private static final String DESCRIPTOR = "com.baidu.che.codriver.ICoDriverService";

        // 事务码由 DuerOS 服务端 Binder 接口定义，必须与 com.baidu.che.codriver 保持一致。
        static final int TRANSACTION_sendCommand = IBinder.FIRST_CALL_TRANSACTION;

        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        public static ICoDriverService asInterface(IBinder obj) {
            if (obj == null) {
                return null;
            }
            IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
            if (iin instanceof ICoDriverService) {
                return (ICoDriverService) iin;
            }
            return new Proxy(obj);
        }

        @Override
        public IBinder asBinder() {
            return this;
        }

        @Override
        public boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code >= IBinder.FIRST_CALL_TRANSACTION && code <= IBinder.LAST_CALL_TRANSACTION) {
                data.enforceInterface(DESCRIPTOR);
            }
            if (code == IBinder.INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            switch (code) {
                case TRANSACTION_sendCommand: {
                    String _arg0 = data.readString();
                    String _arg1 = data.readString();
                    String _arg2 = data.readString();
                    String _arg3 = data.readString();
                    String _result = sendCommand(_arg0, _arg1, _arg2, _arg3);
                    reply.writeNoException();
                    reply.writeString(_result);
                    return true;
                }
                default:
                    return super.onTransact(code, data, reply, flags);
            }
        }

        private static class Proxy implements ICoDriverService {
            private final IBinder mRemote;

            Proxy(IBinder remote) {
                mRemote = remote;
            }

            @Override
            public IBinder asBinder() {
                return mRemote;
            }

            public String getInterfaceDescriptor() {
                return DESCRIPTOR;
            }

            @Override
            public String sendCommand(String pkg, String cmd, String param, String data) throws RemoteException {
                Parcel _data = Parcel.obtain();
                Parcel _reply = Parcel.obtain();
                String _result;
                try {
                    _data.writeInterfaceToken(DESCRIPTOR);
                    _data.writeString(pkg);
                    _data.writeString(cmd);
                    _data.writeString(param);
                    _data.writeString(data);
                    mRemote.transact(TRANSACTION_sendCommand, _data, _reply, 0);
                    _reply.readException();
                    _result = _reply.readString();
                } finally {
                    _reply.recycle();
                    _data.recycle();
                }
                return _result;
            }
        }
    }
}
