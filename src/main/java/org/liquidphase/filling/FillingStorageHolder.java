package org.liquidphase.filling;

/**
 * 允许把 {@link FillingStorage} 挂到 {@code Level} 上（鸭子接口，跨版本混入）。
 */
public interface FillingStorageHolder {

    FillingStorage liquidphase$fillingStorage();
}
