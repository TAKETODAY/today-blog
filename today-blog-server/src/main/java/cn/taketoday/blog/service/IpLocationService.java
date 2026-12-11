/*
 * Copyright 2017 - 2026 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see [https://www.gnu.org/licenses/]
 */

package cn.taketoday.blog.service;

import org.jspecify.annotations.Nullable;

import cn.taketoday.blog.model.IpLocation;
import infra.beans.factory.DisposableBean;
import infra.ip2region.IpSearcher;
import infra.stereotype.Component;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 3.2 2024/11/14 22:51
 */
@Component
public class IpLocationService implements DisposableBean {

  private static final IpSearcher ipSearcher = IpSearcher.forDefaultResourceLocation();

  public @Nullable IpLocation lookup(String ip) {
    var ipLocation = ipSearcher.find(ip);
    if (ipLocation != null) {
      return new IpLocation(ipLocation.country(), ipLocation.province(),
              ipLocation.city(), ipLocation.area(), ipLocation.isp());
    }
    return null;
  }

  @Override
  public void destroy() {
    ipSearcher.close();
  }

}
